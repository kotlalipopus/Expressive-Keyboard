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
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.UserDictionary
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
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
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// 6. СЛОВАРЬ, ПОДСКАЗКИ И АВТОИСПРАВЛЕНИЕ
// Частотные словари на ~50 000 слов (ru/en встроены, остальные скачиваются),
// поиск опечаток с учётом соседних клавиш и осторожные правила замены:
// слово из словаря или выученное (см. LEARNED) не исправляется.
// ============================================================================

/** Куда попал палец: смещение от центра нажатой клавиши в долях её ширины и высоты (-0.5…0.5). */
data class KeyTouch(val dx: Float, val dy: Float)

data class UndoAutoCorrectState(val originalWord: String, val committedText: String)

@Immutable
data class SuggestionChipModel(
    val displayText: String,
    val commitWord: String,
    val isPrimary: Boolean = false,
    val isKeepExact: Boolean = false,
    val isUndo: Boolean = false,
    val isCalculation: Boolean = false,
    val isEmoji: Boolean = false,
    val isAutoCommit: Boolean = false,
    val isExplicitKeep: Boolean = false
) {
    val isEmpty: Boolean get() = commitWord.isEmpty() && !isUndo

    companion object {
        val EMPTY = SuggestionChipModel("", "")
        val EMPTY_ROW = listOf(EMPTY, EMPTY.copy(isPrimary = true), EMPTY)
    }
}

/**
 * [autoCorrection] и [ownCorrection] — варианты полного прогноза с системной
 * проверкой и без неё. Решение при обычном наборе хранится в TypedCorrection.
 */
data class PredictionSnapshot(
    val chips: List<SuggestionChipModel>,
    val autoCorrection: String?,
    val forWord: String,
    val ownCorrection: String? = autoCorrection,
    val usedSystem: Boolean = false,
    /** Слово есть в словаре (или его подтвердила системная проверка). */
    val known: Boolean = false
)

internal class VersionedGlideLexicon(
    private val backing: List<Pair<String, Float>>,
    val structureVersion: Long,
    val endpoints: GlideEndpoints,
    // Optional source for exact matches outside the main trie. Rare forms
    // finish loading later, so don't freeze a null reference in the snapshot.
    private val dictionary: LangDict? = null
) : AbstractList<Pair<String, Float>>(), RandomAccess {
    val rare get() = dictionary?.rare
    override val size: Int get() = backing.size
    override fun get(index: Int): Pair<String, Float> = backing[index]
}

object WordPredictorEngine {
    const val DATA_PREFS = "expressive_keyboard_v8_data"
    private const val KEY_WORDS = "user_words"
    private const val KEY_BIGRAMS = "user_bigrams"
    private const val KEY_TRIGRAMS = "user_trigrams"

    /** "ru:слово" → сколько раз набрано (см. LEARNED). */
    private val userWords = ConcurrentHashMap<String, Int>()
    private val userBigrams = ConcurrentHashMap<String, Int>()
    private val userTrigrams = ConcurrentHashMap<String, Int>()
    /** Вторичные индексы для O(1)-выборки без линейного сканирования 6000+ записей на каждое нажатие/пробел. */
    private val userWordsByLang = ConcurrentHashMap<String, ConcurrentHashMap<String, Int>>()
    private val userWordsByPrefix = ConcurrentHashMap<String, ConcurrentHashMap<String, Int>>()
    private val userBigramsByPrev = ConcurrentHashMap<String, ConcurrentHashMap<String, Int>>()
    private val userTrigramsByPrev = ConcurrentHashMap<String, ConcurrentHashMap<String, Int>>()
    private val userWordsVersion = java.util.concurrent.atomic.AtomicLong(0L)
    private val glideStructureVersion = java.util.concurrent.atomic.AtomicLong(1L)
    private val dicts = ConcurrentHashMap<String, LangDict>()
    private val loading = ConcurrentHashMap.newKeySet<String>()
    /** Словарь изменили, пока он грузился: после загрузки прочитать заново, иначе правка «Моего словаря» теряется. */
    private val staleWhileLoading = ConcurrentHashMap.newKeySet<String>()
    /** Перезагрузка только из-за «Моего словаря»: файлы языка те же, их части можно не читать заново. */
    private val reuseExtras = ConcurrentHashMap.newKeySet<String>()
    /** Слова, добавленные плагинами: язык → слова. */
    @Volatile var pluginWords: Map<String, List<String>> = emptyMap()
        set(value) {
            field = value
            dicts.clear()
            glideCache.clear()
            glideSnapshotCache.clear()
            glideStructureVersion.incrementAndGet()
        }
    @Volatile private var started = false
    @Volatile private var appContext: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundErrors)
    private var saveJob: Job? = null
    private val glideCache = ConcurrentHashMap<String, GlideBase>()
    private class CachedGlideSnapshot(val dictionary: LangDict, val wordsVersion: Long, val lexicon: VersionedGlideLexicon)
    private val glideSnapshotCache = ConcurrentHashMap<String, CachedGlideSnapshot>()
    private val neuralContextLocal = ThreadLocal<String>()
    private val neuralScorerLocal = ThreadLocal<((String) -> Float)?>()
    private val useNeuralInContextLocal = ThreadLocal<Boolean>()

    private fun indexUserWord(langId: String, word: String, count: Int) {
        if (word.isEmpty()) return
        userWordsByLang.computeIfAbsent(langId) { ConcurrentHashMap() }[word] = count
        val pk = "$langId:${foldChar(word[0])}"
        userWordsByPrefix.computeIfAbsent(pk) { ConcurrentHashMap() }[word] = count
    }

    private fun unindexUserWord(langId: String, word: String) {
        if (word.isEmpty()) return
        userWordsByLang[langId]?.remove(word)
        userWordsByPrefix["$langId:${foldChar(word[0])}"]?.remove(word)
    }

    private fun indexUserBigram(langId: String, prev: String, word: String, count: Int) {
        userBigramsByPrev.computeIfAbsent("$langId:$prev") { ConcurrentHashMap() }[word] = count
    }

    private fun indexUserTrigram(langId: String, p2: String, prev: String, word: String, count: Int) {
        userTrigramsByPrev.computeIfAbsent("$langId:$p2|$prev") { ConcurrentHashMap() }[word] = count
    }

    private fun rebuildUserIndexes() {
        val byLang = HashMap<String, ConcurrentHashMap<String, Int>>()
        val byPrefix = HashMap<String, ConcurrentHashMap<String, Int>>()
        for ((k, v) in userWords) {
            val sep = k.indexOf(':')
            if (sep <= 0 || sep + 1 >= k.length) continue
            val langId = k.substring(0, sep)
            val w = k.substring(sep + 1)
            byLang.getOrPut(langId) { ConcurrentHashMap() }[w] = v
            byPrefix.getOrPut("$langId:${foldChar(w[0])}") { ConcurrentHashMap() }[w] = v
        }
        userWordsByLang.clear()
        userWordsByLang.putAll(byLang)
        userWordsByPrefix.clear()
        userWordsByPrefix.putAll(byPrefix)

        val biPrev = HashMap<String, ConcurrentHashMap<String, Int>>()
        for ((k, v) in userBigrams) {
            val bar = k.lastIndexOf('|')
            if (bar <= 0 || bar + 1 >= k.length) continue
            biPrev.getOrPut(k.substring(0, bar)) { ConcurrentHashMap() }[k.substring(bar + 1)] = v
        }
        userBigramsByPrev.clear()
        userBigramsByPrev.putAll(biPrev)

        val triPrev = HashMap<String, ConcurrentHashMap<String, Int>>()
        for ((k, v) in userTrigrams) {
            val bar = k.lastIndexOf('|')
            if (bar <= 0 || bar + 1 >= k.length) continue
            triPrev.getOrPut(k.substring(0, bar)) { ConcurrentHashMap() }[k.substring(bar + 1)] = v
        }
        userTrigramsByPrev.clear()
        userTrigramsByPrev.putAll(triPrev)

        userWordsVersion.incrementAndGet()
        glideStructureVersion.incrementAndGet()
        glideSnapshotCache.clear()
    }

    /** Система просит память, а клавиатура скрыта: сбрасываем то, что пересчитается само. */
    fun trimMemory() {
        glideCache.clear()
        glideSnapshotCache.clear()
        synchronized(nextCache) { nextCache.clear() }
        NeuralLM.trimMemory()
        NeuralSwipeDecoder.trimMemory()
    }
    /** Вызывается в главном потоке, когда словарь загрузился — клавиатура обновляет подсказки. */
    @Volatile var onDictionaryLoaded: (() -> Unit)? = null

    private const val RU_SEED =
        "я ты он она оно мы вы они меня тебя его её нас вас их мне тебе ему ей нам вам им мной тобой " +
        "привет здравствуйте спасибо пожалуйста извини прости хорошо отлично супер класс круто ясно понятно ладно окей ок давай " +
        "сегодня завтра вчера сейчас потом скоро уже ещё еще всегда никогда иногда " +
        "приветик спасибки нормалек погнали увидимся созвонимся спишемся"

    private const val EN_SEED =
        "hello hi hey thanks thank please sorry yes yeah okay ok sure maybe today tomorrow tonight"

    /**
     * Частые английские сокращения с апострофом. В частотном словаре (субтитры) их нет: токенизатор оставил
     * только куски («don», «isn», «wasn»), поэтому не подсказывались «don't», «it's», и свайп не мог их выбрать.
     */
    private val EN_CONTRACTIONS = listOf(
        "don't", "it's", "i'm", "i've", "i'll", "i'd", "you're", "you've", "you'll", "you'd",
        "he's", "he'll", "he'd", "she's", "she'll", "she'd", "it'll", "we're", "we've", "we'll", "we'd",
        "they're", "they've", "they'll", "they'd", "that's", "that'll", "there's", "there'll", "here's",
        "what's", "what'll", "who's", "who'll", "where's", "when's", "why's", "how's", "let's",
        "can't", "won't", "isn't", "aren't", "wasn't", "weren't", "hasn't", "haven't", "hadn't",
        "doesn't", "didn't", "couldn't", "shouldn't", "wouldn't", "mustn't", "needn't", "shan't",
        "ain't", "o'clock", "ma'am", "y'all"
    )

    /** Куда ставим сокращения по частоте: среди самых ходовых слов, но не в начало (там артикли и предлоги). */
    private const val CONTRACTION_RANK = 180

    /** Вставляет сокращения на место частых слов, а не в конец словаря — иначе они считались бы редкими. */
    internal fun addEnglishContractions(all: LinkedHashSet<String>): LinkedHashSet<String> {
        val missing = EN_CONTRACTIONS.filter { it !in all }
        if (missing.isEmpty()) return all
        val out = LinkedHashSet<String>(all.size + missing.size)
        var i = 0
        for (w in all) {
            if (i == CONTRACTION_RANK) out += missing
            out += w
            i++
        }
        if (i <= CONTRACTION_RANK) out += missing
        return out
    }

    /** С чего обычно начинают сообщение — пока ничего не набрано. */
    private val SENTENCE_STARTERS = mapOf(
        "ru" to listOf("я", "привет", "да"),
        "uk" to listOf("я", "привіт", "так"),
        "en" to listOf("i", "hi", "the"),
        "de" to listOf("ich", "hallo", "ja"),
        "es" to listOf("hola", "yo", "sí"),
        "fr" to listOf("je", "salut", "oui"),
        "ro" to listOf("bună", "nu", "să")
    )

    private val ruBigrams: Map<String, List<String>> = mapOf(
        "привет" to listOf("как", "что", "дела"),
        "здравствуйте" to listOf("как", "подскажите", "я"),
        "как" to listOf("дела", "ты", "жизнь"),
        "дела" to listOf("хорошо", "отлично", "у"),
        "что" to listOf("делаешь", "нового", "случилось"),
        "доброе" to listOf("утро", "время", "здоровье"),
        "добрый" to listOf("день", "вечер", "человек"),
        "спокойной" to listOf("ночи", "дороги", "смены"),
        "спасибо" to listOf("большое", "тебе", "за"),
        "большое" to listOf("спасибо", "тебе", "дело"),
        "пожалуйста" to listOf("не", "помоги", "скажи"),
        "я" to listOf("не", "сейчас", "люблю"),
        "ты" to listOf("где", "как", "сегодня"),
        "мы" to listOf("сегодня", "уже", "будем"),
        "не" to listOf("знаю", "могу", "хочу"),
        "очень" to listOf("хорошо", "круто", "вкусно"),
        "давай" to listOf("завтра", "сегодня", "потом"),
        "хорошего" to listOf("дня", "вечера", "настроения"),
        "у" to listOf("меня", "тебя", "нас"),
        "меня" to listOf("все", "нет", "есть"),
        "тебя" to listOf("люблю", "как", "жду"),
        "мне" to listOf("кажется", "нужно", "нравится"),
        "это" to listOf("очень", "просто", "правда"),
        "все" to listOf("хорошо", "отлично", "будет"),
        "всё" to listOf("хорошо", "отлично", "понятно"),
        // частые продолжения в переписке: подсказки следующего слова осмысленны сразу, ещё до обучения
        "где" to listOf("ты", "вы", "мы"),
        "когда" to listOf("будешь", "ты", "придёшь"),
        "почему" to listOf("ты", "не", "так"),
        "сколько" to listOf("стоит", "времени", "можно"),
        "можно" to listOf("я", "мне", "ли"),
        "нужно" to listOf("будет", "было", "что"),
        "надо" to listOf("будет", "было", "подумать"),
        "хочу" to listOf("спать", "есть", "тебя"),
        "буду" to listOf("дома", "через", "ждать"),
        "будешь" to listOf("дома", "завтра", "сегодня"),
        "иду" to listOf("домой", "спать", "гулять"),
        "пойдём" to listOf("гулять", "домой", "завтра"),
        "скоро" to listOf("буду", "приду", "увидимся"),
        "уже" to listOf("иду", "дома", "еду"),
        "еду" to listOf("домой", "на", "в"),
        "сейчас" to listOf("приду", "буду", "занят"),
        "потом" to listOf("напишу", "позвоню", "расскажу"),
        "напиши" to listOf("мне", "когда", "как"),
        "позвони" to listOf("мне", "когда", "как"),
        "перезвоню" to listOf("позже", "через", "тебе"),
        "увидимся" to listOf("завтра", "скоро", "вечером"),
        "доброй" to listOf("ночи", "ночки"),
        "приятного" to listOf("аппетита", "вечера", "дня"),
        "с" to listOf("днём", "праздником", "тобой"),
        "в" to listOf("общем", "смысле", "итоге"),
        "на" to listOf("работе", "связи", "улице"),
        "по" to listOf("дороге", "поводу", "работе"),
        "до" to listOf("завтра", "встречи", "свидания"),
        "без" to listOf("проблем", "понятия", "разницы"),
        "так" to listOf("и", "что", "же"),
        "ну" to listOf("да", "ладно", "вот"),
        "да" to listOf("конечно", "нет", "давай"),
        "нет" to listOf("не", "проблем", "спасибо"),
        "ладно" to listOf("давай", "хорошо", "пока"),
        "хорошо" to listOf("давай", "спасибо", "что"),
        "понятно" to listOf("спасибо", "а", "хорошо"),
        "конечно" to listOf("да", "можно", "давай"),
        "извини" to listOf("пожалуйста", "что", "не"),
        "прости" to listOf("пожалуйста", "меня", "что"),
        "люблю" to listOf("тебя", "вас", "очень"),
        "скучаю" to listOf("по", "очень", "тебе"),
        "жду" to listOf("тебя", "ответа", "встречи"),
        "думаю" to listOf("что", "о", "да"),
        "знаю" to listOf("что", "как", "это"),
        "могу" to listOf("я", "ли", "сегодня"),
        "был" to listOf("на", "в", "дома"),
        "была" to listOf("на", "в", "дома"),
        "этот" to listOf("раз", "день", "момент"),
        "эта" to listOf("неделя", "тема", "песня"),
        "сегодня" to listOf("вечером", "не", "буду"),
        "завтра" to listOf("утром", "вечером", "буду"),
        "вчера" to listOf("вечером", "был", "была"),
        "вы" to listOf("где", "когда", "можете"),
        "они" to listOf("уже", "не", "сказали"),
        "он" to listOf("сказал", "не", "уже"),
        "она" to listOf("сказала", "не", "уже"),
        "тебе" to listOf("нравится", "понравится", "удобно"),
        "вам" to listOf("удобно", "нужно", "спасибо"),
        "мой" to listOf("друг", "номер", "адрес"),
        "моя" to listOf("мама", "подруга", "работа"),
        "через" to listOf("час", "минут", "пять"),
        "минут" to listOf("через", "пять", "десять")
    )

    private val enBigrams: Map<String, List<String>> = mapOf(
        "hello" to listOf("how", "there", "everyone"),
        "hi" to listOf("how", "there", "guys"),
        "hey" to listOf("how", "there", "what"),
        "how" to listOf("are", "much", "was", "is", "did", "about"),
        "are" to listOf("you", "we", "they"),
        "you" to listOf("are", "doing", "get", "know", "later", "so", "soon", "can", "want", "have"),
        "thank" to listOf("you", "goodness", "so"),
        "thanks" to listOf("for", "so", "a"),
        "i" to listOf("am", "will", "have", "don't", "think", "love", "need", "hope", "miss", "forgot"),
        "i'm" to listOf("on", "not", "so", "sorry", "going", "at"),
        "it's" to listOf("going", "not", "a", "okay", "fine", "been"),
        "don't" to listOf("know", "worry", "have", "think", "want"),
        "can't" to listOf("wait", "believe", "make", "find"),
        "won't" to listOf("be", "have", "work"),
        "let's" to listOf("go", "order", "meet", "do", "see"),
        "what" to listOf("are", "time", "do", "is", "about", "to"),
        "good" to listOf("morning", "night", "idea", "time", "luck"),
        "see" to listOf("you", "that", "what", "if"),
        "on" to listOf("my", "the", "your", "time"),
        "my" to listOf("way", "phone", "battery", "friend", "mom"),
        "way" to listOf("home", "to", "back"),
        "let" to listOf("me", "us", "you"),
        "me" to listOf("know", "when", "with", "the", "at"),
        "know" to listOf("when", "what", "if", "how"),
        "when" to listOf("you", "we", "i", "is"),
        "get" to listOf("there", "home", "back", "it"),
        "call" to listOf("you", "me", "back"),
        "back" to listOf("in", "next", "home", "to"),
        "in" to listOf("a", "the", "ten", "five"),
        "a" to listOf("good", "great", "little", "minute", "lot", "few"),
        "can" to listOf("you", "i", "we"),
        "do" to listOf("you", "it", "that", "this"),
        "did" to listOf("you", "not", "that"),
        "will" to listOf("be", "call", "pay", "see", "let"),
        "have" to listOf("to", "a", "any", "you"),
        "to" to listOf("go", "work", "do", "you", "eat", "be", "talk", "die"),
        "go" to listOf("to", "out", "home", "back"),
        "want" to listOf("to", "go", "some"),
        "going" to listOf("to", "out", "home"),
        "need" to listOf("to", "a", "some", "help"),
        "sorry" to listOf("for", "about", "i", "to"),
        "for" to listOf("the", "your", "me", "dinner", "a"),
        "your" to listOf("help", "weekend", "mom", "time"),
        "so" to listOf("much", "tired", "good", "sorry"),
        "too" to listOf("much", "late", "bad"),
        "at" to listOf("home", "the", "work"),
        "right" to listOf("now", "here", "back"),
        "next" to listOf("week", "time", "day"),
        "last" to listOf("night", "week", "time"),
        "this" to listOf("weekend", "afternoon", "morning", "week"),
        "really" to listOf("good", "nice", "great", "sorry"),
        "was" to listOf("really", "your", "a", "great"),
        "is" to listOf("going", "really", "raining", "about", "it"),
        "it" to listOf("is", "was", "cost", "will"),
        "we" to listOf("should", "had", "are", "can", "will"),
        "should" to listOf("hang", "be", "go", "do"),
        "hang" to listOf("out"),
        "pick" to listOf("up"),
        "talk" to listOf("to"),
        "take" to listOf("care", "a", "it"),
        "care" to listOf("of"),
        "feel" to listOf("better", "like", "good"),
        "better" to listOf("soon", "now", "than"),
        "happy" to listOf("birthday", "to", "new"),
        "birthday" to listOf("to"),
        "love" to listOf("you", "it", "this"),
        "miss" to listOf("you"),
        "sleep" to listOf("well"),
        "wait" to listOf("for"),
        "text" to listOf("me", "you"),
        "please" to listOf("send", "let", "call", "help"),
        "send" to listOf("me", "you", "it"),
        "about" to listOf("it", "to", "something", "that"),
        "worry" to listOf("about"),
        "sounds" to listOf("like", "good", "great"),
        "like" to listOf("a", "to", "it", "that"),
        "tell" to listOf("your", "me", "him"),
        "running" to listOf("a", "late"),
        "little" to listOf("late", "bit"),
        "late" to listOf("reply", "for", "tonight"),
        "no" to listOf("problem", "worries", "way")
    )

    private val enTrigrams: Map<String, List<String>> = mapOf(
        "am|going" to listOf("to", "home", "back", "out"),
        "i'm|going" to listOf("to", "home", "back", "out"),
        "we're|going" to listOf("to", "home", "back", "out"),
        "how|are" to listOf("you"),
        "are|you" to listOf("doing", "free", "up", "sure", "okay"),
        "you|doing" to listOf("today", "now", "tonight"),
        "i|am" to listOf("on", "so", "running", "not", "going", "sorry"),
        "am|on" to listOf("my"),
        "on|my" to listOf("way"),
        "my|way" to listOf("home", "to", "back"),
        "what|are" to listOf("you"),
        "you|up" to listOf("to"),
        "let|me" to listOf("know", "see", "check"),
        "me|know" to listOf("when", "if", "what"),
        "know|when" to listOf("you"),
        "when|you" to listOf("get", "can", "are", "have"),
        "you|get" to listOf("there", "home", "back"),
        "see|you" to listOf("later", "next", "soon", "tomorrow", "there"),
        "you|later" to listOf("tonight", "today"),
        "i|will" to listOf("call", "be", "pay", "see", "let", "send"),
        "will|call" to listOf("you"),
        "call|you" to listOf("back", "later", "soon"),
        "you|back" to listOf("in", "next", "soon", "later"),
        "back|in" to listOf("a"),
        "in|a" to listOf("minute", "few", "bit", "second"),
        "can|you" to listOf("help", "pick", "send", "call", "let"),
        "you|help" to listOf("me"),
        "help|me" to listOf("with"),
        "me|with" to listOf("this", "that", "it"),
        "thank|you" to listOf("so", "very", "for"),
        "you|so" to listOf("much"),
        "so|much" to listOf("for"),
        "much|for" to listOf("your", "the"),
        "for|your" to listOf("help", "time", "reply"),
        "i|don't" to listOf("know", "have", "think", "want", "mind"),
        "don't|know" to listOf("what", "if", "how", "why"),
        "know|what" to listOf("to"),
        "what|to" to listOf("do", "say", "eat"),
        "do|you" to listOf("want", "have", "know", "think"),
        "you|want" to listOf("to"),
        "want|to" to listOf("go", "eat", "see", "talk", "do"),
        "to|go" to listOf("out", "to", "home"),
        "go|out" to listOf("for", "tonight", "with"),
        "out|for" to listOf("dinner", "lunch", "a"),
        "what|time" to listOf("are", "is", "do"),
        "time|are" to listOf("we"),
        "are|we" to listOf("meeting", "going"),
        "i|have" to listOf("to", "a", "no"),
        "have|to" to listOf("go", "be", "work", "do"),
        "go|to" to listOf("work", "sleep", "bed", "the"),
        "to|work" to listOf("now", "today", "tomorrow"),
        "am|running" to listOf("a", "late"),
        "running|a" to listOf("little", "bit"),
        "a|little" to listOf("late", "bit"),
        "sorry|for" to listOf("the", "being"),
        "for|the" to listOf("late", "delay", "help"),
        "the|late" to listOf("reply", "response"),
        "have|a" to listOf("good", "great", "nice", "safe"),
        "a|good" to listOf("night", "day", "time", "idea"),
        "good|night" to listOf("and", "sleep"),
        "and|sleep" to listOf("well"),
        "good|morning" to listOf("how", "everyone"),
        "morning|how" to listOf("did", "are"),
        "how|did" to listOf("you"),
        "did|you" to listOf("sleep", "see", "get", "go"),
        "happy|birthday" to listOf("to"),
        "birthday|to" to listOf("you"),
        "i|love" to listOf("you", "it", "this"),
        "love|you" to listOf("so", "too"),
        "i|miss" to listOf("you"),
        "miss|you" to listOf("a", "so", "too"),
        "you|a" to listOf("lot"),
        "we|should" to listOf("hang", "go", "meet"),
        "should|hang" to listOf("out"),
        "hang|out" to listOf("this", "soon", "tomorrow"),
        "out|this" to listOf("weekend", "week"),
        "you|see" to listOf("that", "it", "the"),
        "movie|last" to listOf("night"),
        "it|was" to listOf("really", "so", "great", "good", "a"),
        "was|really" to listOf("good", "nice", "great", "fun"),
        "i|think" to listOf("you", "so", "it", "we"),
        "think|you" to listOf("are", "should", "can"),
        "you|are" to listOf("right", "welcome", "doing", "the"),
        "that|sounds" to listOf("like", "great", "good"),
        "sounds|like" to listOf("a"),
        "like|a" to listOf("great", "good", "plan"),
        "a|great" to listOf("idea", "time", "day", "weekend"),
        "don't|worry" to listOf("about"),
        "worry|about" to listOf("it", "that"),
        "it|is" to listOf("going", "raining", "not", "a", "fine"),
        "is|going" to listOf("to"),
        "going|to" to listOf("be", "go", "get"),
        "to|be" to listOf("fine", "okay", "there", "late"),
        "please|send" to listOf("me"),
        "send|me" to listOf("the", "a", "your"),
        "forgot|my" to listOf("phone", "keys", "wallet"),
        "phone|at" to listOf("home"),
        "battery|is" to listOf("about", "low", "dying"),
        "is|about" to listOf("to"),
        "about|to" to listOf("die", "leave", "go"),
        "text|me" to listOf("when"),
        "me|when" to listOf("you"),
        "free|this" to listOf("afternoon", "weekend", "evening"),
        "i|need" to listOf("to"),
        "need|to" to listOf("talk", "go", "get", "know"),
        "to|talk" to listOf("to"),
        "talk|to" to listOf("you"),
        "to|you" to listOf("about", "soon", "later"),
        "you|about" to listOf("something", "it", "that"),
        "what|do" to listOf("you"),
        "am|so" to listOf("tired", "sorry", "happy", "glad"),
        "so|tired" to listOf("today", "now"),
        "weather|is" to listOf("really", "so", "nice"),
        "is|really" to listOf("nice", "good", "hot", "cold"),
        "nice|today" to listOf("isn't"),
        "raining|outside" to listOf("right"),
        "outside|right" to listOf("now"),
        "will|be" to listOf("there", "back", "home", "late"),
        "be|there" to listOf("in", "soon"),
        "there|in" to listOf("ten", "five", "a"),
        "in|ten" to listOf("minutes"),
        "wait|for" to listOf("me"),
        "for|me" to listOf("at", "to"),
        "me|at" to listOf("the"),
        "at|the" to listOf("entrance", "moment", "office"),
        "how|much" to listOf("does", "is"),
        "much|does" to listOf("it"),
        "does|it" to listOf("cost", "take", "work"),
        "don't|have" to listOf("any", "to", "a", "time"),
        "have|any" to listOf("money", "time", "idea"),
        "will|pay" to listOf("you"),
        "pay|you" to listOf("back"),
        "back|next" to listOf("week"),
        "you|pick" to listOf("up"),
        "pick|up" to listOf("the"),
        "kids|from" to listOf("school"),
        "tell|your" to listOf("mom"),
        "i|said" to listOf("hello", "hi"),
        "how|was" to listOf("your"),
        "was|your" to listOf("weekend", "day"),
        "we|had" to listOf("a"),
        "had|a" to listOf("great", "good", "nice"),
        "i|hope" to listOf("you", "so", "it"),
        "hope|you" to listOf("feel", "have", "are"),
        "you|feel" to listOf("better"),
        "feel|better" to listOf("soon"),
        "take|care" to listOf("of"),
        "care|of" to listOf("yourself"),
        "you|next" to listOf("week", "time")
    )

    private val ruTrigrams: Map<String, List<String>> = mapOf(
        "как|у" to listOf("тебя", "вас", "него"),
        "у|тебя" to listOf("дела", "всё", "все", "есть"),
        "у|меня" to listOf("всё", "все", "нет", "есть"),
        "я|не" to listOf("знаю", "могу", "хочу", "буду", "понял"),
        "не|знаю" to listOf("что", "как", "где", "когда", "почему"),
        "не|могу" to listOf("сейчас", "понять", "сказать", "найти"),
        "всё|будет" to listOf("хорошо", "отлично", "нормально"),
        "все|будет" to listOf("хорошо", "отлично", "нормально"),
        "спасибо|большое" to listOf("за", "тебе", "вам"),
        "что|ты" to listOf("делаешь", "думаешь", "хочешь"),
        "как|ты" to listOf("там", "себя", "думаешь"),
        "где|ты" to listOf("сейчас", "был", "была"),
        "когда|ты" to listOf("будешь", "придёшь", "освободишься"),
        "я|уже" to listOf("иду", "еду", "дома", "на", "в"),
        "я|сейчас" to listOf("на", "в", "не", "занят", "иду"),
        "скоро|буду" to listOf("дома", "на", "у"),
        "напиши|мне" to listOf("когда", "как", "потом"),
        "позвони|мне" to listOf("когда", "как", "пожалуйста"),
        "давай|завтра" to listOf("встретимся", "посмотрим", "созвонимся"),
        "с|днём" to listOf("рождения"),
        "с|днем" to listOf("рождения"),
        "мне|кажется" to listOf("что", "это", "он"),
        "я|думаю" to listOf("что", "да", "нет"),
        "ничего|не" to listOf("понимаю", "знаю", "получается", "страшного"),
        "на|самом" to listOf("деле"),
        "самом|деле" to listOf("это", "я", "не"),
        "в|любом" to listOf("случае"),
        "тем|более" to listOf("что", "я", "не"),
        "потому|что" to listOf("я", "не", "он", "это"),
        "так|что" to listOf("я", "не", "давай", "всё"),
        "если|что" to listOf("пиши", "звони", "напиши", "я"),
        "если|честно" to listOf("я", "то", "не"),
        "может|быть" to listOf("завтра", "потом", "я"),
        "всё|равно" to listOf("не", "я", "буду"),
        "все|равно" to listOf("не", "я", "буду"),
        "как|раз" to listOf("сейчас", "в", "на"),
        "только|что" to listOf("пришёл", "пришла", "увидел", "закончил"),
        "в|общем" to listOf("я", "всё", "не", "да"),
        "по|поводу" to listOf("работы", "встречи", "этого"),
        "доброе|утро" to listOf("как", "всем"),
        "спокойной|ночи" to listOf("сладких", "до")
    )

    private val ruTypos = mapOf(
        "здраствуйте" to "здравствуйте",
        "привкт" to "привет", "првиет" to "привет", "привте" to "привет", "пирвет" to "привет",
        "превет" to "привет", "кка" to "как", "аак" to "как", "длеа" to "дела",
        "спсибо" to "спасибо", "спаисбо" to "спасибо", "сапсибо" to "спасибо", "спасбо" to "спасибо",
        "пожалуста" to "пожалуйста", "пожалуйтса" to "пожалуйста", "пожлуйста" to "пожалуйста",
        "хоршо" to "хорошо", "хрошо" to "хорошо", "хорощо" to "хорошо",
        "сегодян" to "сегодня", "сегдня" to "сегодня", "сегодя" to "сегодня",
        "сйечас" to "сейчас", "сейчса" to "сейчас", "сечас" to "сейчас",
        "потмо" to "потом", "чот" to "что", "чьо" to "что", "жто" to "это", "наврено" to "наверное",
        "кнечно" to "конечно", "коненчо" to "конечно", "конешно" to "конечно",
        "любюл" to "люблю", "тбея" to "тебя", "извени" to "извини", "извените" to "извините",
        "знаеш" to "знаешь", "можеш" to "можешь", "хочеш" to "хочешь", "будеш" to "будешь",
        "делаеш" to "делаешь", "пишеш" to "пишешь", "видиш" to "видишь", "думаеш" to "думаешь",
        "понимаеш" to "понимаешь", "слышиш" to "слышишь", "вобще" to "вообще", "вообше" to "вообще",
        "сдесь" to "здесь", "зделать" to "сделать", "зделал" to "сделал", "зделаю" to "сделаю",
        "черезчур" to "чересчур", "симпотичный" to "симпатичный", "девченка" to "девчонка",
        "ничево" to "ничего", "нормално" to "нормально",
        "впринципе" to "в принципе", "впринцепе" to "в принципе", "незнаю" to "не знаю",
        "потомучто" to "потому что", "вообщем" to "в общем", "вобщем" to "в общем",
        "помоему" to "по-моему", "ктото" to "кто-то", "чтото" to "что-то", "гдето" to "где-то",
        "когдато" to "когда-то", "както" to "как-то", "какойто" to "какой-то",
        "чтонибудь" to "что-нибудь", "ктонибудь" to "кто-нибудь", "какнибудь" to "как-нибудь",
        "всетаки" to "всё-таки", "всётаки" to "всё-таки", "изза" to "из-за", "изпод" to "из-под",
        "досихпор" to "до сих пор",
        "дривет" to "привет", "привт" to "привет", "здравстуй" to "здравствуй", "здравстуйте" to "здравствуйте",
        "пожалуйта" to "пожалуйста", "пажалуйста" to "пожалуйста", "спасиб" to "спасибо", "спаибо" to "спасибо",
        "нормлаьно" to "нормально", "нормаьлно" to "нормально", "понянто" to "понятно", "понятн" to "понятно",
        "работат" to "работает", "рабоатет" to "работает", "неработает" to "не работает",
        "немогу" to "не могу", "нехочу" to "не хочу", "небуду" to "не буду",
        "непонимаю" to "не понимаю", "непомню" to "не помню", "невижу" to "не вижу", "неслышу" to "не слышу",
        "неуверен" to "не уверен", "неуспел" to "не успел", "неполучилось" to "не получилось", "неполучается" to "не получается",
        "покачто" to "пока что", "толькочто" to "только что", "таккак" to "так как", "какбудто" to "как будто",
        "всмысле" to "в смысле", "вцелом" to "в целом", "насамомделе" to "на самом деле", "ксожалению" to "к сожалению",
        "зачемто" to "зачем-то", "почемуто" to "почему-то", "кудато" to "куда-то", "откудато" to "откуда-то",
        "какаято" to "какая-то", "какието" to "какие-то", "какойнибудь" to "какой-нибудь",
        "гденибудь" to "где-нибудь", "когданибудь" to "когда-нибудь",
        "клавиатра" to "клавиатура", "клвиатура" to "клавиатура", "приложене" to "приложение",
        "обновлене" to "обновление", "сообщене" to "сообщение", "переводчк" to "переводчик",
        "телефн" to "телефон", "смартфн" to "смартфон", "интерент" to "интернет",
        "компютер" to "компьютер", "програма" to "программа", "настроки" to "настройки", "настрйоки" to "настройки",
        "плагн" to "плагин", "лагет" to "лагает", "тормзит" to "тормозит",
        "скачть" to "скачать", "установть" to "установить", "отправть" to "отправить",
        "посмотрть" to "посмотреть", "подожд" to "подожди"
    )

    private val enTypos = mapOf(
        "teh" to "the", "hte" to "the", "adn" to "and", "nad" to "and", "taht" to "that",
        "tihs" to "this", "waht" to "what", "hwat" to "what", "hwo" to "how", "yuo" to "you",
        "uoy" to "you", "thnak" to "thank", "thnaks" to "thanks", "plaese" to "please",
        "plesae" to "please", "becuase" to "because", "awsome" to "awesome",
        "tomorow" to "tomorrow", "tommorow" to "tomorrow", "freind" to "friend", "recieve" to "receive",
        "dont" to "don't", "doesnt" to "doesn't", "didnt" to "didn't", "isnt" to "isn't",
        "arent" to "aren't", "wasnt" to "wasn't", "werent" to "weren't",
        "cant" to "can't", "wont" to "won't", "couldnt" to "couldn't", "shouldnt" to "shouldn't",
        "wouldnt" to "wouldn't", "hasnt" to "hasn't", "havent" to "haven't", "hadnt" to "hadn't",
        "im" to "I'm", "ive" to "I've", "youre" to "you're", "youve" to "you've",
        "theyre" to "they're", "thats" to "that's", "whats" to "what's", "heres" to "here's",
        "theres" to "there's", "lets" to "let's", "definately" to "definitely",
        "seperate" to "separate", "occured" to "occurred", "untill" to "until",
        "wierd" to "weird", "beleive" to "believe", "goverment" to "government",
        "alot" to "a lot", "thankyou" to "thank you", "goodnight" to "good night",
        "goodmorning" to "good morning", "ofcourse" to "of course", "rightnow" to "right now",
        "atleast" to "at least", "aswell" to "as well", "incase" to "in case", "infront" to "in front"
    )

    private fun isCyrillic(c: Char): Boolean = c in 'а'..'я' || c == 'ё'

    /** Вариант системной проверки на алфавите этого языка: английские варианты к русскому слову не нужны. */
    private fun sameScript(lang: KeyboardLanguage, w: String): Boolean {
        val c = w.firstOrNull { it.isLetter() }?.lowercaseChar() ?: return false
        return lang.keyPositions.containsKey(c) || lang.keyPositions.containsKey(baseLetter(c))
    }

    fun ensureInitialized(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        appContext = app
        scope.launch {
            runCatching {
                val data = app.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE)
                var wordsRaw = data.getString(KEY_WORDS, null)
                var bigramsRaw = data.getString(KEY_BIGRAMS, null)
                if (wordsRaw == null) {
                    // перенос словаря из v7, где он лежал в файле настроек
                    val legacy = KeyboardPrefs.prefs(app)
                    wordsRaw = legacy.getString("user_learned_words_v7", null)
                    bigramsRaw = legacy.getString("user_learned_bigrams_v7", null)
                    if (wordsRaw != null) legacy.edit().remove("user_learned_words_v7").remove("user_learned_bigrams_v7").apply()
                }
                parseInto(wordsRaw, userWords)
                parseInto(bigramsRaw, userBigrams)
                parseInto(data.getString(KEY_TRIGRAMS, null), userTrigrams)
                // привычки меняются: раз в 30 дней счётчики вдвое меньше, старое уступает недавнему
                val day = System.currentTimeMillis() / 86_400_000L
                val last = data.getLong(KEY_DECAY_DAY, 0L)
                val periods = if (last == 0L) 0 else ((day - last) / DECAY_DAYS).toInt()
                if (last == 0L || periods > 0) data.edit().putLong(KEY_DECAY_DAY, if (last == 0L) day else last + periods * DECAY_DAYS).apply()
                if (periods > 0) {
                    decayInto(userWords, periods, keepLearned = true)
                    decayInto(userBigrams, periods, keepLearned = false)
                    decayInto(userTrigrams, periods, keepLearned = false)
                    scheduleSave(0L)
                }
                rebuildUserIndexes()
            }
            // словари только включённых языков: лишний словарь — это память и полсекунды работы процессора при каждом запуске
            val enabled = runCatching { Languages.enabled(KeyboardPrefs.current(app)) }.getOrDefault(listOf(KeyboardLanguage.RU, KeyboardLanguage.EN))
            enabled.forEach { prepare(app, it) }
        }
    }

    /** Личный словарь Android ("ru:слово", "*:слово" — для всех языков): такие слова никогда не исправляются. */
    @Volatile private var personal: Set<String> = emptySet()
    /** Сокращения из личного словаря: "омв" → "on my way". */
    @Volatile var personalShortcuts: Map<String, String> = emptyMap()
        private set
    @Volatile private var personalLoadedAt = 0L

    /**
     * Читает личный словарь Android (Настройки → Язык → Личный словарь). Доступен только активной клавиатуре,
     * поэтому вызывается из сервиса, не чаще раза в минуту.
     */
    fun loadPersonalDictionary(context: Context) {
        val now = SystemClock.uptimeMillis()
        if (personalLoadedAt != 0L && now - personalLoadedAt < 60_000L) return
        personalLoadedAt = now
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val words = HashSet<String>()
                val shortcuts = HashMap<String, String>()
                app.contentResolver.query(
                    UserDictionary.Words.CONTENT_URI,
                    arrayOf(UserDictionary.Words.WORD, UserDictionary.Words.LOCALE, UserDictionary.Words.SHORTCUT),
                    null, null, null
                )?.use { c ->
                    while (c.moveToNext() && words.size < 20_000) {
                        val w = c.getString(0)?.trim().orEmpty()
                        if (w.isEmpty()) continue
                        val lang = c.getString(1)?.substringBefore('_')?.substringBefore('-')?.lowercase().orEmpty().ifEmpty { "*" }
                        words += "$lang:${w.lowercase()}"
                        val sc = c.getString(2)?.trim()?.lowercase()
                        if (!sc.isNullOrEmpty()) shortcuts[sc] = w
                    }
                }
                personal = words
                personalShortcuts = shortcuts
            }
        }
    }

    private fun isPersonal(lang: KeyboardLanguage, lower: String): Boolean {
        // своё слово не исправляется, даже если похоже на частую ошибку («щас») или файл был большим и слова не «выучены»
        if (dicts[lang.dict ?: lang.id]?.mine?.containsKey(lower) == true) return true
        val p = personal
        return p.isNotEmpty() &&("*:$lower" in p || "${lang.id}:$lower" in p || "${lang.locale.substringBefore('-')}:$lower" in p)
    }

    /** Место «Моего словаря» в списке слов: после стольких самых частых слов языка. */
    private const val MY_WORDS_RANK = 1500

    private const val KEY_DECAY_DAY = "decay_day"
    private const val DECAY_DAYS = 30L

    /**
     * Затухание счётчика за periods периодов. Выученное слово им не забывается: иначе через несколько месяцев
     * его снова начало бы исправлять, поэтому число не опускается ниже порога, которого уже достигло.
     */
    internal fun decayedCount(n: Int, periods: Int, keepLearned: Boolean): Int {
        val v = n shr periods.coerceAtMost(30)
        if (!keepLearned) return v
        return when {
            n >= LEARNED_TYPO -> max(v, LEARNED_TYPO)
            n >= LEARNED -> max(v, LEARNED)
            else -> v
        }
    }

    private fun decayInto(map: ConcurrentHashMap<String, Int>, periods: Int, keepLearned: Boolean) {
        for ((k, n) in map) {
            val v = decayedCount(n, periods, keepLearned)
            if (v <= 0) map.remove(k) else map[k] = v
        }
    }

    /** Старые ключи без языка ("слово") получают язык по алфавиту. */
    private fun parseInto(raw: String?, target: ConcurrentHashMap<String, Int>) {
        if (raw.isNullOrBlank()) return
        runCatching {
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val key = if (':' in k) k else (if (k.firstOrNull()?.let(::isCyrillic) == true) "ru:" else "en:") + k
                target[key] = json.optInt(k, 1)
            }
        }
    }

    /** Загружает словарь языка в фоне (если ещё нет). */
    fun prepare(context: Context, lang: KeyboardLanguage, force: Boolean = false) {
        val app = context.applicationContext
        appContext = appContext ?: app
        val code = lang.dict ?: lang.id
        if (!force && dicts.containsKey(code)) return
        if (!loading.add(code)) {
            if (force) staleWhileLoading.add(code)
            return
        }
        staleWhileLoading.remove(code)
        val reuse = reuseExtras.remove(code)
        scope.launch {
            var restart = false
            try {
                var words = LinkedHashSet<String>()
                val pack = TypingPacks.read(app, code)
                (pack?.words ?: Dictionaries.read(app, code))?.let { list ->
                    list.forEach { if (it.isNotBlank()) words += Dictionaries.normalizeWord(code, it.trim()) }
                }
                when (code) {
                    "ru" -> RU_SEED.split(' ').forEach { if (it.isNotBlank()) words += it }
                    "en" -> {
                        EN_SEED.split(' ').forEach { if (it.isNotBlank()) words += it }
                        words = addEnglishContractions(words)
                    }
                }
                pluginWords[lang.id]?.let { words += it.map { w -> w.lowercase() } }
                // свои слова пользователя не исправляются (dict.mine), но и не считаются самыми частыми: раньше они
                // вставали в начало списка, и последнее добавленное слово («hoon») предлагалось после каждого пробела
                // и при наборе любого слова. Теперь они идут после частых слов языка (если словарь у языка есть)
                val mineCase = HashMap<String, String>()
                readMyWords(app)[code]?.takeIf { it.isNotEmpty() }?.let { mine ->
                    // в словаре всё в нижнем регистре, а как писать — помнит mineCase
                    val own = LinkedHashSet<String>()
                    for (m in mine) {
                        val lower = m.lowercase()
                        if (own.add(lower)) mineCase[lower] = m
                    }
                    val base = words.filter { it.lowercase() !in own }
                    val at = min(base.size, MY_WORDS_RANK)
                    words.clear()
                    words.addAll(base.subList(0, at))
                    words.addAll(own)
                    words.addAll(base.subList(at, base.size))
                }
                val main = words.toList()
                // сначала частые слова — подсказки работают сразу; редкие формы дочитываются следом
                val dict = LangDict(main)
                dict.mine = mineCase
                if (staleWhileLoading.remove(code)) {
                    // «Мой словарь» поменяли, пока читали файлы: этот вариант уже устарел
                    restart = true
                    return@launch
                }
                // перезагрузка после правки «Моего словаря»: пары слов, ошибки и имена от неё не зависят —
                // берём готовые, а не читаем большие файлы заново
                val previous = if (reuse) dicts[code] else null
                if (previous != null) {
                    dict.typos = previous.typos
                    dict.bigrams = previous.bigrams
                    dict.trigrams = previous.trigrams
                    dict.names = previous.names
                }
                dicts[code] = dict
                glideCache.remove(code)
                glideSnapshotCache.clear()
                glideStructureVersion.incrementAndGet()
                withContext(Dispatchers.Main) { onDictionaryLoaded?.invoke() }
                if (previous == null || previous.typos.isEmpty()) dict.typos = Dictionaries.readTypos(app, code)
                dict.rare = Dictionaries.loadRare(app, code, main.size)
                if (code == "ru" || code == "en") dict.rare?.prepareEdges(main)
                if (dict.bigrams == null) dict.bigrams = pack?.bigrams ?: Dictionaries.readBigrams(app, code)
                if (dict.trigrams == null) dict.trigrams = pack?.trigrams ?: Dictionaries.readTrigrams(app, code)
                if (dict.names.isEmpty()) dict.names = Dictionaries.readNames(app, code)
            } finally {
                loading.remove(code)
                if (restart || staleWhileLoading.contains(code)) prepare(app, lang, force = true)
            }
        }
        if (lang.dict != null) Dictionaries.ensureAsync(app, lang)
    }

    /** Словарь без чтения файлов — для проверки качества исправлений на компьютере (app/src/test). */
    internal fun installDictionary(
        lang: KeyboardLanguage,
        words: List<String>,
        rare: List<Pair<String, Int>> = emptyList(),
        typos: Map<String, String> = emptyMap(),
        bigrams: BigramModel? = null,
        names: Set<String> = emptySet(),
        trigrams: BigramModel? = null
    ) {
        val code = lang.dict ?: lang.id
        val normalized = if (code == "ro") words.map { Dictionaries.normalizeWord(code, it) }.distinct() else words
        dicts[code] = LangDict(normalized, rare.takeIf { it.isNotEmpty() }?.let { RareWords(it, normalized.size) }, typos).also {
            if (code == "ru" || code == "en") it.rare?.prepareEdges(normalized)
            it.bigrams = bigrams
            it.trigrams = trigrams
            it.names = names
        }
        glideCache.remove(code)
        glideSnapshotCache.clear()
        glideStructureVersion.incrementAndGet()
    }

    private const val KEY_MY_WORDS = "my_words"
    /** Предел «Моего словаря» на язык: больше подсказки только замедляют набор. */
    const val MAX_MY_WORDS = 100_000

    /** «Мой словарь»: слова, которые пользователь добавил сам (с диакритикой и т. п.). Ключ — код словаря языка. */
    fun readMyWords(context: Context): Map<String, List<String>> = runCatching {
        val raw = context.applicationContext.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE).getString(KEY_MY_WORDS, null)
            ?: return@runCatching emptyMap()
        val json = JSONObject(raw)
        json.keys().asSequence().associateWith { k ->
            val a = json.getJSONArray(k)
            (0 until a.length()).map { a.getString(it) }
        }
    }.getOrDefault(emptyMap())

    private fun writeMyWords(context: Context, map: Map<String, List<String>>) {
        val json = JSONObject()
        for ((k, v) in map) if (v.isNotEmpty()) json.put(k, org.json.JSONArray(v))
        context.applicationContext.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MY_WORDS, json.toString()).apply()
    }

    /**
     * Разбирает слова по одному: проверка та же, что была при импорте, но без строки со всем файлом.
     * Слова копятся до [MAX_MY_WORDS]; дальше файл можно не читать.
     */
    private class MyWordCollector(private val known: MutableSet<String>) {
        val fresh = ArrayList<String>()
        var tokens = 0
            private set
        val full: Boolean get() = known.size >= MAX_MY_WORDS

        /** true — слово добавлено; false — не подошло или словарь уже полон. */
        fun add(token: String): Boolean {
            if (full) return false
            tokens++
            // типографский апостроф (don’t) — как обычный: раньше такое слово молча отбрасывалось
            val w = token.trim().trim('.', '!', '?', ':', '"', '«', '»', '(', ')', '[', ']', '“', '”', '„')
                .replace('’', '\'').replace('ʼ', '\'')
            if (w.length < 2 || w.length > 40 || !w.all(::isWordChar)) return false
            // регистр сохраняем: имена и названия («Анна», «iPhone») подсказываются так, как их записали;
            // слово целиком заглавными («ПРИВЕТ») — не повод всегда писать капсом
            val lower = w.lowercase()
            if (!known.add(lower)) return false
            fresh.add(if (w.length > 1 && w.all { !it.isLetter() || it.isUpperCase() }) lower else w)
            return true
        }
    }

    private fun isWordSeparator(c: Char): Boolean = c.isWhitespace() || c == ',' || c == ';'

    /** Строки файла по одной, не длиннее [max] символов: огромный файл в память целиком не попадает. */
    private class BoundedLines(private val reader: Reader, private val max: Int) {
        private val buf = CharArray(1 shl 16)
        private var pos = 0
        private var len = 0
        private val sb = StringBuilder()
        /** Строка оборвана по пределу — остаток файла читать бессмысленно. */
        var cut = false
            private set

        private fun nextChar(): Int {
            if (pos >= len) {
                len = reader.read(buf)
                pos = 0
                if (len <= 0) return -1
            }
            return buf[pos++].code
        }

        fun next(): String? {
            sb.setLength(0)
            cut = false
            var c = nextChar()
            if (c == -1) return null
            while (c != -1 && c != '\n'.code) {
                if (c != '\r'.code) {
                    if (sb.length >= max) {
                        cut = true
                        return sb.toString()
                    }
                    sb.append(c.toChar())
                }
                c = nextChar()
            }
            return sb.toString()
        }
    }

    /** Читатель с определением кодировки по BOM (выгрузки Gboard бывают в UTF-16). */
    private fun textReader(input: InputStream): Reader {
        val bin = if (input is BufferedInputStream) input else BufferedInputStream(input, 1 shl 16)
        bin.mark(4)
        val b0 = bin.read()
        val b1 = bin.read()
        bin.reset()
        val charset = when {
            b0 == 0xFF && b1 == 0xFE -> Charsets.UTF_16LE
            b0 == 0xFE && b1 == 0xFF -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return InputStreamReader(bin, charset)
    }

    /** Добавляет слова из текста (через пробел, запятую или строки); возвращает, сколько новых добавлено. */
    fun addMyWords(context: Context, lang: KeyboardLanguage, raw: String): Int {
        val app = context.applicationContext
        appContext = appContext ?: app
        val code = lang.dict ?: lang.id
        val all = readMyWords(app).toMutableMap()
        val old = all[code].orEmpty()
        val known = old.mapTo(HashSet()) { it.lowercase() }
        val collector = MyWordCollector(known)
        var i = 0
        while (i < raw.length && !collector.full) {
            while (i < raw.length && isWordSeparator(raw[i])) i++
            val start = i
            while (i < raw.length && !isWordSeparator(raw[i])) i++
            if (i > start) collector.add(raw.substring(start, i))
        }
        // слово сразу «знакомое», но не самое частое: небольшой список запоминаем и движком
        if (collector.tokens <= 200) for (w in collector.fresh) learn(lang, "", w.lowercase(), LEARNED)
        val added = collector.fresh.size
        if (added > 0) {
            all[code] = collector.fresh.asReversed() + old
            writeMyWords(app, all)
            invalidate(code, sameFiles = true)
        }
        return added
    }

    /**
     * Личный словарь из файла потоками: слова через пробел, запятую или по строкам. Понимает выгрузку Gboard
     * («сокращение⇥слово⇥язык») и списки с частотами; строки с # пропускаются. Файл на сотни мегабайт
     * не читается целиком — импорт останавливается, как только в словаре набралось [MAX_MY_WORDS] слов.
     * Поток закрывает вызывающий.
     */
    fun importMyWords(context: Context, lang: KeyboardLanguage, input: InputStream): Int {
        val app = context.applicationContext
        appContext = appContext ?: app
        val code = lang.dict ?: lang.id
        val all = readMyWords(app).toMutableMap()
        val old = all[code].orEmpty()
        val known = old.mapTo(HashSet()) { it.lowercase() }
        val collector = MyWordCollector(known)
        val lines = BoundedLines(textReader(input), 1 shl 20)
        var first = true
        while (!collector.full) {
            var line = lines.next() ?: break
            if (first) {
                line = line.removePrefix("\uFEFF")
                first = false
            }
            if (!line.startsWith("#")) {
                // выгрузка Gboard: «сокращение<TAB>слово<TAB>язык»; две колонки — «слово<TAB>частота»
                val cols = line.split('\t')
                val fromColumn = when {
                    cols.size >= 3 -> cols[1]
                    cols.size == 2 -> cols[0]
                    else -> null
                }
                if (fromColumn != null) {
                    // фраза из выгрузки — не слово
                    if (fromColumn.none { it.isWhitespace() }) collector.add(fromColumn)
                } else {
                    var i = 0
                    while (i < line.length && !collector.full) {
                        while (i < line.length && isWordSeparator(line[i])) i++
                        val start = i
                        while (i < line.length && !isWordSeparator(line[i])) i++
                        if (i > start) collector.add(line.substring(start, i))
                    }
                }
            }
            if (lines.cut) break
        }
        // как в addMyWords: небольшой список слово сразу «знакомое» и для движка, большой файл его не засоряет
        if (collector.tokens <= 200) for (w in collector.fresh) learn(lang, "", w.lowercase(), LEARNED)
        val added = collector.fresh.size
        if (added > 0) {
            all[code] = collector.fresh.asReversed() + old
            writeMyWords(app, all)
            invalidate(code, sameFiles = true)
        }
        return added
    }

    /** Сырые данные выученного (для резервной копии): слова, пары слов, «Мой словарь». */
    fun exportUserData(context: Context): Map<String, String> {
        val data = context.applicationContext.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE)
        return listOf(KEY_WORDS, KEY_BIGRAMS, KEY_MY_WORDS).mapNotNull { k -> data.getString(k, null)?.let { k to it } }.toMap()
    }

    /**
     * Восстановление из копии: слова добавляются к уже выученным (счётчик — больший из двух),
     * «Мой словарь» объединяется. Ничего из выученного на этом телефоне не теряется.
     * Возвращает число слов в копии.
     */
    fun mergeUserData(context: Context, raw: Map<String, String>): Int {
        val app = context.applicationContext
        appContext = appContext ?: app
        val w = ConcurrentHashMap<String, Int>().also { parseInto(raw[KEY_WORDS], it) }
        val b = ConcurrentHashMap<String, Int>().also { parseInto(raw[KEY_BIGRAMS], it) }
        val data = app.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE)
        synchronized(this) {
            // сначала в файл: если движок ещё грузит словарь, он прочитает уже объединённое
            val fw = ConcurrentHashMap<String, Int>().also { parseInto(data.getString(KEY_WORDS, null), it) }
            val fb = ConcurrentHashMap<String, Int>().also { parseInto(data.getString(KEY_BIGRAMS, null), it) }
            w.forEach { (k, v) -> fw.merge(k, v, ::maxOf) }
            b.forEach { (k, v) -> fb.merge(k, v, ::maxOf) }
            data.edit()
                .putString(KEY_WORDS, JSONObject(fw.toMap()).toString())
                .putString(KEY_BIGRAMS, JSONObject(fb.toMap()).toString())
                .commit()
        }
        if (started) {
            w.forEach { (k, v) -> userWords.merge(k, v, ::maxOf) }
            b.forEach { (k, v) -> userBigrams.merge(k, v, ::maxOf) }
            glideCache.clear()
            rebuildUserIndexes()
            scheduleSave(0L)
        }
        var my = 0
        raw[KEY_MY_WORDS]?.let { m ->
            runCatching {
                val json = JSONObject(m)
                val all = readMyWords(app).toMutableMap()
                for (code in json.keys()) {
                    val a = json.getJSONArray(code)
                    val incoming = (0 until a.length()).map { a.getString(it) }
                    val old = all[code].orEmpty()
                    val known = old.mapTo(HashSet()) { it.lowercase() }
                    val fresh = incoming.filter { known.add(it.lowercase()) }
                    my += incoming.size
                    if (fresh.isNotEmpty()) {
                        all[code] = (old + fresh).take(MAX_MY_WORDS)
                        invalidate(code, sameFiles = true)
                    }
                }
                writeMyWords(app, all)
            }
        }
        return w.size + my
    }

    fun clearMyWords(context: Context, lang: KeyboardLanguage) {
        val app = context.applicationContext
        appContext = appContext ?: app
        val code = lang.dict ?: lang.id
        val all = readMyWords(app).toMutableMap()
        val list = all.remove(code) ?: return
        writeMyWords(app, all)
        // слово могли выучить под любым языком с этим словарём
        val ids = Languages.all.filter { (it.dict ?: it.id) == code }.map { it.id }.ifEmpty { listOf(lang.id) }
        list.forEach { w ->
            val lw = w.lowercase()
            ids.forEach { id ->
                userWords.remove("$id:$lw")
                unindexUserWord(id, lw)
            }
        }
        userWordsVersion.incrementAndGet()
        glideStructureVersion.incrementAndGet()
        glideSnapshotCache.clear()
        scheduleSave(500L)
        invalidate(code, sameFiles = true)
    }

    fun removeMyWord(context: Context, lang: KeyboardLanguage, word: String) {
        val app = context.applicationContext
        appContext = appContext ?: app
        val code = lang.dict ?: lang.id
        val all = readMyWords(app).toMutableMap()
        val list = all[code] ?: return
        val lower = word.lowercase()
        all[code] = list.filterNot { it.lowercase() == lower }
        writeMyWords(app, all)
        forget(lang, lower)
        invalidate(code, sameFiles = true)
    }

    /**
     * Перечитать словарь после правки «Моего словаря». Старый остаётся в работе, пока грузится новый:
     * раньше его сразу выкидывали, и на полсекунды-секунду пропадали подсказки и исправления.
     */
    fun invalidate(code: String, sameFiles: Boolean = false) {
        if (sameFiles) reuseExtras.add(code) else reuseExtras.remove(code)
        glideCache.remove(code)
        glideSnapshotCache.clear()
        glideStructureVersion.incrementAndGet()
        typoLike.clear()
        val ctx = appContext
        val lang = Languages.all.firstOrNull { (it.dict ?: it.id) == code }
        if (ctx == null || lang == null) {
            dicts.remove(code)
            return
        }
        prepare(ctx, lang, force = true)
    }

    private fun dictFor(lang: KeyboardLanguage): LangDict? {
        val d = dicts[lang.dict ?: lang.id]
        if (d == null) appContext?.let { prepare(it, lang) }
        return d
    }

    /** Есть ли полноценный словарь (а не только пара сотен слов-затравок). */
    fun hasDictionary(lang: KeyboardLanguage): Boolean = (dicts[lang.dict ?: lang.id]?.size ?: 0) >= 3000

    private fun uKey(lang: KeyboardLanguage, w: String) = "${lang.id}:$w"

    /** Буква, огласовка, полупробел или апостроф/дефис внутри слова. */
    fun isWordChar(c: Char): Boolean {
        if (c.isLetter() || c == '\'' || c == '-' || c == '’' || c == Languages.ZERO_WIDTH_NON_JOINER || c == '\u200d') return true
        val t = Character.getType(c)
        return t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt()
    }

    fun learn(lang: KeyboardLanguage, previous: String, word: String, boost: Int = 1, previous2: String = "") {
        val w = lookupForm(word.trim(), lang)
        if (w.length < 2 || !w.all(::isWordChar)) return
        val k = uKey(lang, w)
        val prevCount = userWords[k] ?: 0
        val newCount = prevCount + boost
        userWords[k] = newCount
        indexUserWord(lang.id, w, newCount)
        userWordsVersion.incrementAndGet()
        if (prevCount < LEARNED && newCount >= LEARNED) {
            // Перестройка префиксного дерева свайпа нужна только когда новое OOV-слово впервые проходит порог LEARNED.
            val d = dictFor(lang)
            // Rare words are outside the swipe trie even if rankOf knows them.
            if (d == null || (d.rank[glideSpelling(lang, w)] ?: Int.MAX_VALUE) >= 60_000) {
                glideStructureVersion.incrementAndGet()
            }
        }
        val p = previous.trim().lowercase()
        if (p.isNotEmpty() && p.all(::isWordChar)) {
            val key = "${lang.id}:$p|$w"
            val biCount = (userBigrams[key] ?: 0) + 1
            userBigrams[key] = biCount
            indexUserBigram(lang.id, p, w, biCount)
            val p2 = previous2.trim().lowercase()
            if (p2.isNotEmpty() && p2.all(::isWordChar)) {
                val tKey = "${lang.id}:$p2|$p|$w"
                val triCount = (userTrigrams[tKey] ?: 0) + 1
                userTrigrams[tKey] = triCount
                indexUserTrigram(lang.id, p2, p, w, triCount)
            }
        }
        scheduleSave(3000L)
    }

    /** Забыть слово (долгое нажатие на подсказку). */
    fun forget(lang: KeyboardLanguage, word: String) {
        val w = word.trim().lowercase()
        val removedCount = userWords.remove(uKey(lang, w)) ?: 0
        unindexUserWord(lang.id, w)
        if (removedCount > 0) {
            userWordsVersion.incrementAndGet()
            if (removedCount >= LEARNED) glideStructureVersion.incrementAndGet()
            glideSnapshotCache.remove(lang.id)
        }
        val langPrefix = "${lang.id}:"
        val suffix = "|$w"
        userBigrams.keys.filter { it.startsWith(langPrefix) && it.endsWith(suffix) }.forEach { k ->
            userBigrams.remove(k)
            val bar = k.lastIndexOf('|')
            if (bar > 0) userBigramsByPrev[k.substring(0, bar)]?.remove(w)
        }
        userTrigrams.keys.filter { it.startsWith(langPrefix) && it.endsWith(suffix) }.forEach { k ->
            userTrigrams.remove(k)
            val bar = k.lastIndexOf('|')
            if (bar > 0) userTrigramsByPrev[k.substring(0, bar)]?.remove(w)
        }
        scheduleSave(500L)
    }

    fun flush() = scheduleSave(0L)

    fun clearUserData() {
        userWords.clear()
        userBigrams.clear()
        userTrigrams.clear()
        userWordsByLang.clear()
        userWordsByPrefix.clear()
        userBigramsByPrev.clear()
        userTrigramsByPrev.clear()
        typoLike.clear()
        userWordsVersion.incrementAndGet()
        glideStructureVersion.incrementAndGet()
        trimMemory()
        scheduleSave(0L)
    }

    private fun scheduleSave(delayMs: Long) {
        val app = appContext ?: return
        synchronized(this) {
            saveJob?.cancel()
            saveJob = scope.launch {
                if (delayMs > 0) delay(delayMs)
                runCatching {
                    val topWords = userWords.entries.sortedByDescending { it.value }.take(6000)
                    val topBigrams = userBigrams.entries.sortedByDescending { it.value }.take(6000)
                    val topTrigrams = userTrigrams.entries.sortedByDescending { it.value }.take(4000)
                    val wj = JSONObject()
                    topWords.forEach { wj.put(it.key, it.value) }
                    val bj = JSONObject()
                    topBigrams.forEach { bj.put(it.key, it.value) }
                    val tj = JSONObject()
                    topTrigrams.forEach { tj.put(it.key, it.value) }
                    app.getSharedPreferences(DATA_PREFS, Context.MODE_PRIVATE).edit()
                        .putString(KEY_WORDS, wj.toString())
                        .putString(KEY_BIGRAMS, bj.toString())
                        .putString(KEY_TRIGRAMS, tj.toString())
                        .apply()
                    // Ограничиваем рост карт в памяти долгоживущего IME-процесса.
                    var pruned = false
                    if (userWords.size > 7500) {
                        val keep = topWords.mapTo(HashSet(topWords.size * 2)) { it.key }
                        userWords.keys.removeIf { it !in keep }
                        pruned = true
                    }
                    if (userBigrams.size > 7500) {
                        val keep = topBigrams.mapTo(HashSet(topBigrams.size * 2)) { it.key }
                        userBigrams.keys.removeIf { it !in keep }
                        pruned = true
                    }
                    if (userTrigrams.size > 5000) {
                        val keep = topTrigrams.mapTo(HashSet(topTrigrams.size * 2)) { it.key }
                        userTrigrams.keys.removeIf { it !in keep }
                        pruned = true
                    }
                    if (typoLike.size > 10_000) typoLike.clear()
                    if (pruned) rebuildUserIndexes()
                }
                // копия в папку пользователя: переживает переустановку (не чаще раза в несколько минут)
                LearnedBackup.autoSave(app)
            }
        }
    }

    private fun userCount(lang: KeyboardLanguage, lower: String) = userWords[uKey(lang, lower)] ?: 0

    /**
     * Незнакомое слово становится «своим» (не исправляется и подсказывается), когда набрано 3 раза
     * или его явно оставили, выбрав «как есть» в подсказках.
     */
    private const val LEARNED = 3
    /**
     * Похожее на опечатку частого слова («привит» рядом с «привет») становится своим только после стольких наборов:
     * раньше одной отмены исправления ⌫ хватало, чтобы опечатка навсегда перестала исправляться.
     */
    const val LEARNED_TYPO = 8
    private val typoLike = ConcurrentHashMap<String, Boolean>()

    /** Слово выучено: набрано достаточно раз (опечатке частого слова — заметно больше). */
    private fun learned(lang: KeyboardLanguage, lower: String): Boolean {
        val n = userCount(lang, lower)
        if (n < LEARNED) return false
        if (n >= LEARNED_TYPO) return true
        // The edit-distance alphabet contains no hyphen. Punctuation
        // omissions still need the same learning threshold as other typos.
        if (lang.baseId == "ru" && (lower in hyphenated || hyphenFix(lang, lower) != null)) return false
        return !looksLikeTypo(lang, lower)
    }

    /** В одной правке (другая буква, лишняя/пропущенная буква, перестановка) от частого слова словаря. */
    private fun looksLikeTypo(lang: KeyboardLanguage, lower: String): Boolean = typoLike.getOrPut(uKey(lang, lower)) {
        val d = dictFor(lang) ?: return@getOrPut false
        if (lower.length < 3 || d.rankOf(lower) in 0 until 20_000) return@getOrPut false
        fun frequent(w: String) = d.rank[w]?.let { it < 15_000 } == true
        val letters = lang.keyPositions.keys.filter { it.isLetter() && it.isLowerCase() }
        val sb = StringBuilder(lower)
        for (i in lower.indices) {
            // лишняя буква
            if (frequent(lower.removeRange(i, i + 1))) return@getOrPut true
            // другая буква: соседняя клавиша или созвучная («привит» — «привет»)
            for (c in letters) {
                if (c == lower[i]) continue
                sb.setCharAt(i, c)
                if (frequent(sb.toString())) return@getOrPut true
            }
            sb.setCharAt(i, lower[i])
            if (i + 1 < lower.length) {
                val sw = lower.substring(0, i) + lower[i + 1] + lower[i] + lower.substring(i + 2)
                if (frequent(sw)) return@getOrPut true
            }
        }
        // пропущенная буква
        for (i in 0..lower.length) for (c in letters) {
            if (frequent(lower.substring(0, i) + c + lower.substring(i))) return@getOrPut true
        }
        false
    }

    /** Место в словаре может отличаться от позиции в списке: не все слова доступны для свайпа. */
    private class GlideBase(val dictionary: LangDict) {
        val words = ArrayList<Pair<String, Float>>(min(dictionary.size, 60_000))
        private val positions = IntArray(min(dictionary.size, 60_000)) { -1 }

        init {
            for (i in positions.indices) {
                val w = dictionary.words[i]
                if (w.length < 2 || !w.all(::isWordChar) || dictionary.rank[w] != i) continue
                positions[i] = words.size
                words += w to kotlin.math.ln(1f + i / 20f)
            }
        }

        val endpoints = GlideEndpoints(words)

        fun indexOf(word: String): Int {
            val rank = dictionary.rank[word] ?: return -1
            return positions.getOrElse(rank) { -1 }
        }
    }

    // Immutable after publication. Only allocate pages with changed weights,
    // instead of copying up to 60,000 entries after each committed word.
    private class PersonalizedGlideWords(
        private val base: List<Pair<String, Float>>
    ) : AbstractList<Pair<String, Float>>(), RandomAccess {
        private val pages = arrayOfNulls<Array<Pair<String, Float>?>>((base.size + 63) / 64)
        private val added = ArrayList<Pair<String, Float>>()

        override val size get() = base.size + added.size
        override fun get(index: Int): Pair<String, Float> {
            if (index >= base.size) return added[index - base.size]
            return pages[index ushr 6]?.get(index and 63) ?: base[index]
        }

        fun setPrior(index: Int, entry: Pair<String, Float>) {
            val slot = index ushr 6
            val page = pages[slot] ?: arrayOfNulls<Pair<String, Float>>(64).also { pages[slot] = it }
            page[index and 63] = entry
        }

        fun append(entry: Pair<String, Float>) { added.add(entry) }
    }

    /** Словарь для печати свайпом: слово → штраф за редкость (кэшируется по версии словаря и пользовательских слов). */
    fun glideLexicon(lang: KeyboardLanguage): List<Pair<String, Float>> {
        val code = lang.dict ?: lang.id
        val d = dictFor(lang) ?: return initialGlideLexicon(lang, code)
        val ver = userWordsVersion.get()
        glideSnapshotCache[lang.id]?.let { snap ->
            if (snap.dictionary === d && snap.wordsVersion == ver) return snap.lexicon
        }
        val base = glideCache[code]?.takeIf { it.dictionary === d }
            ?: GlideBase(d).also { glideCache[code] = it }
        val langUser = userWordsByLang[lang.id]
        val structVer = glideStructureVersion.get()
        if (langUser.isNullOrEmpty()) {
            val wrapped = VersionedGlideLexicon(base.words, structVer, base.endpoints, d)
            glideSnapshotCache[lang.id] = CachedGlideSnapshot(d, ver, wrapped)
            return wrapped
        }
        var result: PersonalizedGlideWords? = null
        for ((raw, n) in langUser) {
            val w = glideSpelling(lang, raw)
            val index = base.indexOf(w)
            if (index < 0 && (n < LEARNED || w.length < 2 || !w.all(::isWordChar))) continue
            val pen = max(0f, 3f - kotlin.math.ln(1f + n))
            if (index >= 0 && pen >= base.words[index].second) continue
            val out = result ?: PersonalizedGlideWords(base.words).also { result = it }
            if (index < 0) out.append(w to pen)
            else if (pen < out[index].second) out.setPrior(index, w to pen)
        }
        val wrapped = VersionedGlideLexicon(result ?: base.words, structVer, base.endpoints, d)
        glideSnapshotCache[lang.id] = CachedGlideSnapshot(d, ver, wrapped)
        return wrapped
    }

    /** Короткий запасной список до загрузки основного словаря. */
    private fun initialGlideLexicon(lang: KeyboardLanguage, code: String): List<Pair<String, Float>> {
        val seed = when (code) {
            "ru" -> RU_SEED
            "en" -> EN_SEED
            else -> ""
        }
        val out = LinkedHashMap<String, Float>()
        seed.split(' ').forEachIndexed { i, w ->
            if (w.length >= 2) out[w] = kotlin.math.ln(1f + i / 10f)
        }
        if (lang.baseId == "ru") {
            for (word in hyphenated.values) out[word] = kotlin.math.ln(1f + out.size / 10f)
        }
        appContext?.let { ctx ->
            readMyWords(ctx)[code]?.forEachIndexed { i, word ->
                val w = word.lowercase()
                if (w.length >= 2 && w.all(::isWordChar)) out[w] = kotlin.math.ln(1f + i / 10f)
            }
        }
        val langUser = userWordsByLang[lang.id]
        if (!langUser.isNullOrEmpty()) {
            for ((raw, n) in langUser) {
                val w = glideSpelling(lang, raw)
                if (w.length < 2 || !w.all(::isWordChar) || (n < LEARNED && w !in out)) continue
                out[w] = min(out[w] ?: Float.MAX_VALUE, max(0f, 3f - kotlin.math.ln(1f + n)))
            }
        }
        return out.toList()
    }

    // Called on pointer up. Never start a dictionary load on the UI thread.
    internal fun frequentPair(lang: KeyboardLanguage, pair: String): Boolean =
        pair.length == 2 && (dicts[lang.dict ?: lang.id]?.rank?.get(pair) ?: Int.MAX_VALUE) < 500

    internal fun commonWord(lang: KeyboardLanguage, word: String): Boolean =
        word.length >= 3 && word.all { it.isLetter() } &&
            (dictFor(lang)?.rank?.get(word.lowercase()) ?: Int.MAX_VALUE) < 15_000

    /** Слово знакомо: есть в словаре любого загруженного языка с тем же алфавитом или набрано вами хотя бы дважды. */
    private fun isKnown(lower: String, lang: KeyboardLanguage): Boolean {
        if (learned(lang, lower) || isPersonal(lang, lower)) return true
        if (rawTypoFix(lang, lower) != null || hyphenFix(lang, lower) != null) return false
        val own = dictFor(lang)
        if (own != null && own.rankOf(lower) >= 0) return true
        for ((_, d) in dicts) if (d !== own && d.rankOf(lower) >= 0) return true
        return false
    }

    private fun applyCase(word: String, cap: Boolean, allCaps: Boolean): String = when {
        word.isEmpty() -> word
        allCaps -> word.uppercase()
        cap -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    // ---------------------------------------------------------------- опечатки

    /**
     * Недавно отменённые исправления: слово → до какого времени его не трогать (даже в режиме инкогнито).
     * Раньше отмена действовала, пока жив процесс клавиатуры (днями) — одна отмена выключала исправление слова.
     */
    private val rejectedUntil = ConcurrentHashMap<String, Long>()
    private const val REJECT_MS = 10 * 60_000L

    /** Для тестов: забыть недавние отмены исправлений. */
    internal fun clearRejections() = rejectedUntil.clear()

    private fun isRejected(key: String): Boolean {
        val t = rejectedUntil[key] ?: return false
        if (System.currentTimeMillis() < t) return true
        rejectedUntil.remove(key)
        return false
    }
    // Уверенность относится к конкретному расчёту с его контекстом и касаниями.
    internal data class Correction(val text: String?, val confident: Boolean = false)
    /**
     * Сколько раз системная проверка назвала «словом из словаря» явную опечатку. Без словаря языка она так
     * отвечает на всё подряд — после трёх таких ответов её мнение для языка не учитывается до перезапуска.
     */
    private val systemMisses = ConcurrentHashMap<String, MutableSet<String>>()
    /**
     * Сколько раз системная проверка пометила как «опечатку» частое правильное слово из нашего словаря.
     * Бывает, когда системный спеллчекер (Samsung/MIUI/Gboard) настроен на другую локаль или без словаря языка.
     */
    private val systemFalsePositives = ConcurrentHashMap<String, MutableSet<String>>()

    fun rejectCorrection(lang: KeyboardLanguage, word: String) {
        rejectedUntil[uKey(lang, lookupForm(word.trim(), lang))] = System.currentTimeMillis() + REJECT_MS
    }

    private fun baseLetter(c: Char): Char = foldChar(c)

    private fun collapseRepeats(s: String): String = buildString(s.length) {
        var prev = '\u0000'
        for (c in s) if (c != prev) { append(c); prev = c }
    }

    private fun adjacent(lang: KeyboardLanguage, a: Char, b: Char): Boolean {
        val pa = lang.keyPositions[a] ?: return false
        val pb = lang.keyPositions[b] ?: return false
        return abs(pa.first - pb.first) <= 1f && abs(pa.second - pb.second) <= 1.01f
    }

    /**
     * Модель опечаток. Все цены — в «натах» (−ln вероятности), как в Gboard: цена слова = цена ошибок пальца
     * (по геометрии касаний) + редкость слова − контекст. Слово из словаря сравнивается с тем, что набрано,
     * на одной шкале, поэтому порог «исправлять или нет» один и понятный. Числа подобраны на проверке
     * app/src/test (AutocorrectEval): тысячи слов, «напечатанных» с разбросом касаний живого пальца.
     */
    internal object Typo {
        /** Разброс касаний вокруг центра клавиши — в долях её ширины и высоты. */
        @JvmField var sigmaX = 0.33f
        @JvmField var sigmaY = 0.25f
        @JvmField var subFar = 6.4f
        @JvmField var subNear = 2.8f
        @JvmField var subSound = 4.0f
        @JvmField var subAccent = 0.9f
        @JvmField var subMin = 0.25f
        @JvmField var del = 6.0f
        @JvmField var delDouble = 3.4f
        @JvmField var delNeighbor = 5.0f
        @JvmField var ins = 3.5f
        @JvmField var insDouble = 2.0f
        @JvmField var insSoft = 3.5f
        @JvmField var swap = 3.2f
        /** Вес редкости слова: ln(1 + место в частотном списке / lmK). */
        @JvmField var lmScale = 1.12f
        @JvmField var lmK = 20f
        /** Цена «набранное — не опечатка, а незнакомое слово»: базовая и за каждую букву после четвёртой. */
        @JvmField var keepNormal = 9.45f
        @JvmField var keepSafe = 7.8f
        @JvmField var keepPerChar = 0.58f
        /** Два варианта ближе этого — в осторожном режиме не угадываем. */
        @JvmField var ambiguousSafe = 1.0f
        /** Слово из словаря исправляется, только если вариант вероятнее на столько. */
        @JvmField var knownMargin = 3.0f
        @JvmField var knownMinRank = 4000
        @JvmField var split = 6.0f
        /** Бонус слову из языковой модели: ctxWeight · (ctxCap + ln P(слово | предыдущее)). */
        @JvmField var ctxWeight = 0.95f
        @JvmField var ctxCap = 6.25f
        /** Известное слово меняется по контексту, только если у соседнего варианта -ln P не больше этого. */
        @JvmField var realWordMaxCost = 2.0f
        /** ...и правка стоит не больше этого: один промах по соседней клавише. */
        @JvmField var realWordMaxEdit = 2.5f
        /** Слова частотнее этого места (предлоги, союзы) по контексту не меняются. */
        @JvmField var realWordMinRank = 300
        /** Сила контекста в продолжениях по префиксу. */
        @JvmField var ctxCompletion = 2.9f
        /** Исправление в другое слово может быть на столько менее вероятным, чем лучшее продолжение набранного. */
        @JvmField var prefixSlack = 0.5f
        /** Два возможных дописывания ближе этого — не дописываем за человека. */
        @JvmField var extAmbiguous = 1.2f
        /** Дописывание с опечаткой: предел цены опечатки, надбавка к оценке и перевес, нужный против точного продолжения. */
        @JvmField var fuzzyMaxEdit = 6.5f
        @JvmField var fuzzyExtra = 0.5f
        @JvmField var fuzzyMargin = 1.0f
        /** Сколько самых частых слов с набранным началом сравниваются по контексту. */
        @JvmField var completionPool = 48
    }

    /** −ln P(касание | клавиша target) с точностью до константы: касание по клавише typed со смещением touch. */
    private fun touchCost(lang: KeyboardLanguage, typed: Char, touch: KeyTouch, target: Char): Float {
        val p = lang.keyPositions[typed] ?: return Float.MAX_VALUE
        val q = lang.keyPositions[target] ?: return Float.MAX_VALUE
        val dx = (p.second + touch.dx - q.second) / Typo.sigmaX
        val dy = (p.first + touch.dy - q.first) / Typo.sigmaY
        return 0.5f * (dx * dx + dy * dy)
    }

    /**
     * Буквы, которые путают на слух, а не пальцем: «спосибо», «сигодня», «дила».
     * Такие ошибки — самые частые в русском, поэтому стоят дешевле промаха по далёкой клавише.
     */
    private val SOUND_ALIKE = run {
        val ru = listOf("ао", "еи", "ея", "иы", "еэ", "юу", "ёо", "шщ", "ьъ", "зс", "дт", "бп", "вф", "гк", "жш", "цс", "ия")
        val latin = listOf("ae", "ei", "io", "ou", "ua", "ai", "eo", "yi", "ck", "cs", "sz", "sc")
        val pairs = ru + latin
        val table = arrayOfNulls<String>(pairs.maxOf { maxOf(it[0], it[1]) }.code + 1)
        for ((a, b) in pairs.map { it[0] to it[1] }) {
            table[a.code] = table[a.code].orEmpty() + b
            table[b.code] = table[b.code].orEmpty() + a
        }
        table
    }

    private fun soundAlike(a: Char, b: Char) = SOUND_ALIKE.getOrNull(a.code)?.contains(b) == true

    /** Мягкие буквы, которые чаще всего пропускают при быстром наборе. */
    private fun softLetter(c: Char) = c == 'ь' || c == 'ъ' || c == 'й' || c == '\'' || c == '-'

    /**
     * Цена того, что вместо b нажали a. Если известно, куда попал палец, решает геометрия: касание у границы
     * «а» и «о» делает замену почти бесплатной, удар точно в центр «а» — дорогой.
     */
    private fun subCost(lang: KeyboardLanguage, a: Char, b: Char, touch: KeyTouch?): Float {
        if (a == b) return 0f
        if (baseLetter(a) == baseLetter(b)) return Typo.subAccent
        val sound = if (soundAlike(a, b)) Typo.subSound else Typo.subFar
        val p = lang.keyPositions[a] ?: return min(sound, Typo.subFar)
        val q = lang.keyPositions[b] ?: return min(sound, Typo.subFar)
        if (touch != null) {
            val x = p.second + touch.dx
            val y = p.first + touch.dy
            val dx = (x - q.second) / Typo.sigmaX
            val dy = (y - q.first) / Typo.sigmaY
            val ox = (x - p.second) / Typo.sigmaX
            val oy = (y - p.first) / Typo.sigmaY
            val spatial = 0.5f * (dx * dx + dy * dy) - 0.5f * (ox * ox + oy * oy)
            return min(sound, spatial.coerceIn(Typo.subMin, Typo.subFar))
        }
        val near = abs(p.first - q.first) <= 1f && abs(p.second - q.second) <= 1.01f
        return min(sound, if (near) Typo.subNear else Typo.subFar)
    }

    // У синхронного исправления и фоновых подсказок свои буферы. Храним только
    // числовые цены, без ссылок на введённый текст и координаты касаний.
    private const val MAX_EDIT_LENGTH = 30
    private val editRows = ThreadLocal.withInitial { Array(4) { FloatArray(MAX_EDIT_LENGTH + 1) } }

    /** Цена превращения набранного typed в слово dict (взвешенное расстояние Дамерау–Левенштейна), выход после limit. */
    private fun editCost(lang: KeyboardLanguage, typed: String, dict: String, limit: Float, touches: List<KeyTouch?>?): Float {
        val n = typed.length
        val m = dict.length
        if (n > MAX_EDIT_LENGTH || m > MAX_EDIT_LENGTH) return Float.MAX_VALUE
        val rows = editRows.get()!!
        var prev2 = rows[0]
        var prev = rows[1]
        prev[0] = 0f
        // пропущенная буква: удвоенную («класный» → «классный») и мягкий знак пропускают чаще всего
        val insCost = rows[2]
        for (j in 1..m) {
            val b = dict[j - 1]
            insCost[j] = when {
                j >= 2 && dict[j - 2] == b -> Typo.insDouble
                softLetter(b) -> Typo.insSoft
                else -> Typo.ins
            }
            prev[j] = prev[j - 1] + insCost[j]
        }
        var cur = rows[3]
        // перестановка смотрит на два ряда назад — выходим, только если оба ряда уже дороже лимита
        var prevMin = 0f
        for (i in 1..n) {
            val a = typed[i - 1]
            val touch = touches?.getOrNull(i - 1)
            // лишняя буква: дешевле, если это дубль или соседняя клавиша (задели две сразу)
            val delCost = when {
                i >= 2 && typed[i - 2] == a -> Typo.delDouble
                (i >= 2 && adjacent(lang, typed[i - 2], a)) || (i < n && adjacent(lang, typed[i], a)) -> Typo.delNeighbor
                else -> Typo.del
            }
            cur[0] = prev[0] + delCost
            var rowMin = cur[0]
            for (j in 1..m) {
                val b = dict[j - 1]
                var v = min(
                    prev[j - 1] + subCost(lang, a, b, touch),
                    min(prev[j] + delCost, cur[j - 1] + insCost[j])
                )
                if (i >= 2 && j >= 2 && a == dict[j - 2] && typed[i - 2] == b) v = min(v, prev2[j - 2] + Typo.swap)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > limit && prevMin > limit) return Float.MAX_VALUE
            prevMin = rowMin
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        return prev[m]
    }

    /** Редкость слова: −ln частоты по закону Ципфа, с точностью до константы. */
    private fun freqCost(rank: Int): Float = Typo.lmScale * kotlin.math.ln(1f + rank / Typo.lmK)

    // Включая промахи: неизвестное предыдущее слово ищем в файле один раз на
    // запрос, а не для каждого из десятков кандидатов. В общем кэше его нет.
    private class ContextRows(lang: KeyboardLanguage, val prev: String, p2: String) {
        private val pair = if (p2.isEmpty()) null else "$p2|$prev"
        private val dictionary = dicts[lang.dict ?: lang.id]
        val bi = dictionary?.bigrams?.row(prev)
        val tri = pair?.let { dictionary?.trigrams?.row(it) }
        val biPrefix = "${lang.id}:$prev|"
        val triPrefix = pair?.let { "${lang.id}:$it|" }
        val curatedTri = if (pair != null) when (lang.baseId) {
            "ru" -> ruTrigrams[pair]
            "en" -> enTrigrams[pair]
            else -> null
        } else null
        val curatedBi = when (lang.baseId) {
            "ru" -> ruBigrams[prev]
            "en" -> enBigrams[prev]
            else -> null
        }
    }

    private val contextRowsLocal = ThreadLocal<ContextRows>()

    private fun contextRows(lang: KeyboardLanguage, prev: String): ContextRows {
        val active = contextRowsLocal.get()
        if (active?.prev == prev) return active
        val result = ContextRows(lang, prev, prev2Local.get().orEmpty())
        // При проверке разбиения слова не вытесняем основной контекст.
        if (active == null) contextRowsLocal.set(result)
        return result
    }

    /** Бонус за то, что слово часто идёт после предыдущего («доброе» → «утро») или пары слов («how are» → «you»). */
    private fun contextBonus(lang: KeyboardLanguage, prev: String, w: String): Float {
        if (prev.isEmpty()) return 0f
        return contextBonus(contextRows(lang, prev), w)
    }

    private fun contextBonus(rows: ContextRows, w: String): Float {
        var bonus = 0f
        if (userBigrams.isNotEmpty()) {
            val n = userBigrams[rows.biPrefix + w] ?: 0
            if (n > 0) bonus += min(2.6f, 0.95f + 0.6f * kotlin.math.ln(1f + n))
        }
        if (rows.triPrefix != null && userTrigrams.isNotEmpty()) {
            val tn = userTrigrams[rows.triPrefix + w] ?: 0
            if (tn > 0) bonus += min(3.4f, 1.4f + 0.8f * kotlin.math.ln(1f + tn))
        }
        val triIdx = rows.curatedTri?.indexOf(w) ?: -1
        if (triIdx >= 0) bonus += (2.3f - triIdx * 0.25f).coerceAtLeast(1.1f)
        val biIdx = rows.curatedBi?.indexOf(w) ?: -1
        if (biIdx >= 0) bonus += (1.55f - biIdx * 0.14f).coerceAtLeast(0.75f)
        val biCost = rows.bi?.cost(w) ?: -1f
        val triCost = rows.tri?.cost(w) ?: -1f
        val biBonus = if (biCost >= 0f) (Typo.ctxWeight * (Typo.ctxCap - biCost)).coerceAtLeast(0.2f) else 0f
        val triBonus = if (triCost >= 0f) (Typo.ctxWeight * 1.32f * (Typo.ctxCap - triCost)).coerceAtLeast(0.35f) else 0f
        bonus += when {
            triBonus > 0f && biBonus > 0f -> 0.72f * triBonus + 0.28f * biBonus + 0.25f
            triBonus > 0f -> triBonus
            else -> biBonus
        }
        // Не применяем NeuralLM при проверке уже известных слов (rareWordFix / realWordFix),
        // чтобы слова из BERT-словаря не вытесняли валидные склонения/спряжения, разбитые на ##-токены.
        if (useNeuralInContextLocal.get() == true) {
            neuralScorerLocal.get()?.let { scorer ->
                bonus += (scorer(w) * 0.55f).coerceAtMost(3.2f)
            }
        }
        return bonus
    }

    private val nextCache = object : LinkedHashMap<String, Map<Char, Float>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<Char, Float>>?) = size > 96
    }

    fun cachedNextLetters(lang: KeyboardLanguage, prefix: String): Map<Char, Float>? =
        synchronized(nextCache) { nextCache["${lang.id}:${prefix.lowercase()}"] }

    /**
     * ln P(следующая буква | начало слова) по частотному словарю и вашим словам — для динамических зон клавиш.
     * Пусто — такого начала в словаре нет (имя, сленг): тогда зоны ничего не сдвигают.
     */
    fun nextLetters(lang: KeyboardLanguage, prefix: String, checkActive: (() -> Unit)? = null): Map<Char, Float> {
        val p = prefix.lowercase()
        val key = "${lang.id}:$p"
        cachedNextLetters(lang, p)?.let { return it }
        val d = dictFor(lang)
        if (d == null || d.size < 3000) return emptyMap()
        val weights = HashMap<Char, Float>()
        var lo = 0
        var hi = d.sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (d.sorted[mid] < p) lo = mid + 1 else hi = mid
        }
        var i = lo
        while (i < d.sorted.size && d.sorted[i].startsWith(p)) {
            if (i and 255 == 0) checkActive?.invoke()
            val w = d.sorted[i]
            if (w.length > p.length) {
                val r = d.rank[w] ?: Int.MAX_VALUE / 2
                val c = w[p.length]
                // апостроф/дефис — не клавиша: в динамические зоны они попасть не должны
                if (c.isLetter()) weights[c] = (weights[c] ?: 0f) + 1f / (r + 30f)
            }
            i++
        }
        val bucket = if (p.isNotEmpty()) userWordsByPrefix["${lang.id}:${foldChar(p[0])}"] else userWordsByLang[lang.id]
        if (!bucket.isNullOrEmpty()) {
            var checked = 0
            for ((w, n) in bucket) {
                if (checked++ and 255 == 0) checkActive?.invoke()
                if (n < LEARNED || w.length <= p.length || !w.startsWith(p)) continue
                val c = w[p.length]
                if (c.isLetter()) weights[c] = (weights[c] ?: 0f) + 0.01f * n
            }
        }
        val total = weights.values.sum()
        val out = if (total <= 0f) emptyMap() else weights.mapValues { (_, v) -> kotlin.math.ln(v / total) }
        checkActive?.invoke()
        synchronized(nextCache) { nextCache[key] = out }
        return out
    }

    /** Бонус слову свайпа за предыдущее слово и пару слов («доброе» → «утро», «как дела» → «сегодня»). */
    fun glideContext(lang: KeyboardLanguage, previous: String, previous2: String = ""): (String) -> Float {
        val p = previous.trim().lowercase()
        if (p.isEmpty()) return { 0f }
        val p2 = previous2.trim().lowercase()
        val rows = ContextRows(lang, p, p2)
        return { w -> contextBonus(rows, w) }
    }

    /** Свои слова: набранное много раз дешевле. */
    private fun userBonus(lang: KeyboardLanguage, w: String): Float = 0.8f * kotlin.math.ln(1f + userCount(lang, w))

    internal class Candidate(val word: String, val cost: Float, val score: Float, val rank: Int)

    /** Расчёт для устаревшего набора прерывается: пока считали, пользователь уже нажал следующую букву. */
    private class Cancelled : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private val cancelCheck = ThreadLocal<(() -> Boolean)?>()
    /** Слово перед предыдущим (для троек) — на время одного predict. */
    private val prev2Local = ThreadLocal<String>()

    private fun checkCancelled() {
        if (cancelCheck.get()?.invoke() == true) throw Cancelled()
    }

    /** Ближайшие слова словаря к набранному: score = цена ошибок + редкость − контекст (меньше — вероятнее). */
    internal fun nearWords(
        lower: String,
        lang: KeyboardLanguage,
        maxCost: Float,
        limit: Int = 4,
        prev: String = "",
        touches: List<KeyTouch?>? = null,
        multiTouch: Boolean = false
    ): List<Candidate> {
        if (lower.length > MAX_EDIT_LENGTH) return emptyList()
        val d = dictFor(lang) ?: return emptyList()
        val maxLenDiff = if (lower.length <= 4) 1 else 2
        val p = prev.trim().lowercase()
        val best = ArrayList<Candidate>()
        checkCancelled()
        // кандидаты из индекса SymSpell; варианты с диакритикой и свёрнутые повторы («оформленый»→«оформленный», «Missisipi»→«Mississippi»)
        val idx = HashSet<Int>()
        d.similar(lower, idx)
        d.lookupCollapsed(lower, idx)
        val plain = foldWord(lower)
        if (plain != lower) {
            d.similar(plain, idx)
            d.lookupCollapsed(plain, idx)
        }
        for (di in d.diacriticMatches(plain)) idx += di
        // Повторная орфографическая согласная + ещё одна правка (только для длинных слов от 7 букв)
        if (lower.length >= 7) {
            val allowedDup = if (lang.baseId == "en") "clmnprsfbgd" else "нслмпкфрбгжз"
            var hasSpellingDup = false
            for (i in 1 until lower.length - 1) {
                if (lower[i] == lower[i + 1] && lower[i] in allowedDup) { hasSpellingDup = true; break }
            }
            if (hasSpellingDup) {
                val col = collapseRepeats(lower)
                if (col.length >= 5) d.similar(col, idx)
            }
            // Перестановка соседних + ещё одна правка («acheivment»→«achievement», «возращаеться»→«возвращается»),
            // но только если сама перестановка не является редким словом словаря («опечтаки»→«опечатки», а не «отпечатки»).
            val swChars = lower.toCharArray()
            var rareSwapHit = false
            for (i in 0 until swChars.size - 1) {
                if (swChars[i] == swChars[i + 1]) continue
                val tmp = swChars[i]; swChars[i] = swChars[i + 1]; swChars[i + 1] = tmp
                if ((d.rare?.rankOf(String(swChars)) ?: -1) >= 0) {
                    rareSwapHit = true
                    swChars[i + 1] = swChars[i]; swChars[i] = tmp
                    break
                }
                swChars[i + 1] = swChars[i]; swChars[i] = tmp
            }
            if (!rareSwapHit) {
                for (i in 0 until swChars.size - 1) {
                    if (swChars[i] == swChars[i + 1]) continue
                    val tmp = swChars[i]; swChars[i] = swChars[i + 1]; swChars[i + 1] = tmp
                    d.similarNear(String(swChars), idx)
                    swChars[i + 1] = swChars[i]; swChars[i] = tmp
                }
            }
        }
        // две ошибки пальцем («скпзатб» → «сказать») индекс с одной удалённой буквой не находит:
        // ищем ещё от вариантов набранного, где одна буква заменена правдоподобной соседней
        if (lower.length >= 3) {
            val chars = lower.toCharArray()
            val uncertain = if (multiTouch && lower.length in 4..18 && touches != null) {
                ArrayList<Pair<Int, Char>>(9)
            } else null
            for (i in chars.indices) {
                val a = chars[i]
                for (c in plausibleKeys(lang, a, touches?.getOrNull(i))) {
                    chars[i] = c
                    val variant = String(chars)
                    d.similarNear(variant, idx)
                    if (lower.length >= 7) d.lookupCollapsed(variant, idx)
                    if (uncertain != null && uncertain.size < 9) {
                        val tap = touches?.getOrNull(i)
                        if (tap != null && max(abs(tap.dx), abs(tap.dy)) >= 0.26f && subCost(lang, a, c, tap) < 3.2f) {
                            uncertain.add(i to c)
                        }
                    }
                }
                chars[i] = a
            }
            // Два или три+ вероятных промаха у границ клавиш и ещё одна правка в словарном индексе.
            if (uncertain != null && uncertain.size >= 2) {
                for (i in 1 until uncertain.size) {
                    val (a, x) = uncertain[i]
                    chars[a] = x
                    for (j in 0 until i) {
                        val (b, y) = uncertain[j]
                        if (a == b) continue
                        chars[b] = y
                        d.similarNear(String(chars), idx)
                        chars[b] = lower[b]
                    }
                    chars[a] = lower[a]
                }
                // При быстром/небрежном наборе (3+ промаха у границ клавиш) пробуем комбинации лучших замен по разным позициям.
                val byPos = LinkedHashMap<Int, Pair<Char, Float>>()
                for ((pos, ch) in uncertain) {
                    val sc = subCost(lang, lower[pos], ch, touches?.getOrNull(pos))
                    val prevBest = byPos[pos]
                    if (prevBest == null || sc < prevBest.second) byPos[pos] = ch to sc
                }
                if (byPos.size >= 3) {
                    val topPos = byPos.entries.sortedBy { it.value.second }.take(5)
                    val kCount = topPos.size
                    // Все подмножества из 3..kCount замен (при kCount <= 5 это максимум 16 вариантов!)
                    val masks = 1 shl kCount
                    for (mask in 7 until masks) {
                        if (Integer.bitCount(mask) < 3) continue
                        for (bit in 0 until kCount) {
                            if ((mask and (1 shl bit)) != 0) chars[topPos[bit].key] = topPos[bit].value.first
                        }
                        d.similarNear(String(chars), idx)
                        for (bit in 0 until kCount) {
                            if ((mask and (1 shl bit)) != 0) chars[topPos[bit].key] = lower[topPos[bit].key]
                        }
                    }
                }
            }
        }
        checkCancelled()
        var checked = 0
        for (i in idx) {
            if (checked++ and 63 == 0) checkCancelled()
            val w = d.words[i]
            if (abs(w.length - lower.length) > maxLenDiff || w == lower) continue
            val cost = editCost(lang, lower, w, maxCost, touches)
            if (cost > maxCost) continue
            val score = cost + freqCost(i) - userBonus(lang, w) - contextBonus(lang, p, w)
            best += Candidate(w, cost, score, i)
        }
        best.sortBy { it.score }
        return best.distinctBy { it.word }.take(limit)
    }

    private class PlausibleNeighborhood(val keys: List<Char>, val adjacentKeys: Set<Char>)

    private class PlausibleLayout(val language: KeyboardLanguage) {
        val byKey = HashMap<Char, PlausibleNeighborhood>()
    }

    // Only the most recent layout is held by each typing/prediction thread. Compare
    // by identity: stock and custom layouts can share a language ID but not geometry.
    private val plausibleLayout = ThreadLocal<PlausibleLayout>()

    /** Nearby keys and similar sounds, in the original keyboard-key order. */
    internal fun plausibleKeys(lang: KeyboardLanguage, a: Char, touch: KeyTouch?): List<Char> {
        val index = plausibleLayout.get()?.takeIf { it.language === lang }
            ?: PlausibleLayout(lang).also { plausibleLayout.set(it) }
        val neighborhood = index.byKey[a] ?: run {
            val keys = ArrayList<Char>(6)
            val nearby = HashSet<Char>()
            for (c in lang.keyPositions.keys) {
                if (c == a || !c.isLetter()) continue
                val isAdjacent = adjacent(lang, a, c)
                if (isAdjacent) nearby += c
                if (isAdjacent || soundAlike(a, c)) keys += c
            }
            PlausibleNeighborhood(keys, nearby).also {
                // Words under an external cursor may contain letters not on
                // this layout; do not retain arbitrary input characters.
                if (a in lang.keyPositions) index.byKey[a] = it
            }
        }
        if (touch == null || neighborhood.adjacentKeys.isEmpty()) return neighborhood.keys
        val ownCost = touchCost(lang, a, touch, a)
        return neighborhood.keys.filter { c ->
            c !in neighborhood.adjacentKeys || touchCost(lang, a, touch, c) - ownCost < 5f
        }
    }

    /** Однобуквенные слова, которые можно отделить пропущенным пробелом. */
    private fun singleLetterWord(lang: KeyboardLanguage, s: String): Boolean = when (lang.baseId) {
        "ru" -> s in RU_SINGLE
        "en" -> s == "a" || s == "i"
        else -> false
    }

    private val RU_SINGLE = setOf("в", "с", "и", "к", "у", "я", "а", "о")

    /** Пропущенный пробел: «приветкак» → «привет как», «вкино» → «в кино». Возвращает пару и её цену. */
    private fun splitWords(lower: String, lang: KeyboardLanguage, normal: Boolean, prev: String): Pair<String, Float>? {
        if (lower.length < (if (normal) 5 else 6)) return null
        val d = dictFor(lang) ?: return null
        // обе части — частые слова: иначе «вкусняшка» превращается в «вкус няшка»
        val maxRank = if (normal) 15_000 else 5_000
        var bestText: String? = null
        var bestScore = Float.MAX_VALUE
        for (k in 1 until lower.length) {
            val l = lower.substring(0, k)
            val r = lower.substring(k)
            if (l.length == 1 && !singleLetterWord(lang, l)) continue
            if (r.length == 1 && !singleLetterWord(lang, r)) continue
            val rl = d.rank[l]?.takeIf { it <= maxRank } ?: continue
            val rr = d.rank[r]?.takeIf { it <= maxRank } ?: continue
            // Внутри пары второе слово следует за (предыдущим, первым).
            val pairBonus = contextBonus(ContextRows(lang, l, prev), r)
            if (r.length == 1 && pairBonus < 2.2f) continue
            val firstBonus = contextBonus(lang, prev, l).coerceIn(0f, 3f)
            val score = Typo.split + freqCost(rl) + freqCost(rr) - pairBonus - 0.6f * firstBonus
            if (score < bestScore) {
                bestScore = score
                bestText = "$l $r"
            }
        }
        val text = bestText ?: return null
        return text to bestScore
    }

    /**
     * Насколько вероятно, что набранное — начало слова, которое ещё не дописали: оценка лучшего продолжения
     * (редкость − контекст, как у исправлений; меньше — вероятнее). Нет продолжений — Float.MAX_VALUE.
     */
    private fun unfinishedScore(lower: String, lang: KeyboardLanguage, prev: String): Float {
        val d = dictFor(lang) ?: return Float.MAX_VALUE
        var i = lowerBound(d.sorted, lower)
        var seen = 0
        // три самых частых продолжения: контекст считаем только для них
        val top = arrayOfNulls<String>(3)
        val ranks = intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
        while (i < d.sorted.size && seen < 400) {
            val w = d.sorted[i++]
            if (!w.startsWith(lower)) break
            seen++
            if (w.length == lower.length) continue
            val r = d.rank[w] ?: continue
            var k = 2
            if (r >= ranks[k]) continue
            while (k > 0 && r < ranks[k - 1]) { ranks[k] = ranks[k - 1]; top[k] = top[k - 1]; k-- }
            ranks[k] = r; top[k] = w
        }
        var best = Float.MAX_VALUE
        for (k in 0..2) {
            val w = top[k] ?: continue
            best = min(best, freqCost(ranks[k]) - userBonus(lang, w) - contextBonus(lang, prev, w))
        }
        // продолжение, обычное именно после предыдущего слова, даже если само слово не из частых
        if (prev.isNotEmpty()) d.bigrams?.next(prev)?.forEach { w ->
            if (w.length > lower.length && w.startsWith(lower)) {
                val r = d.rankOf(w).takeIf { it >= 0 } ?: 100_000
                best = min(best, freqCost(r) - userBonus(lang, w) - contextBonus(lang, prev, w))
            }
        }
        return best
    }

    private fun lowerBound(sorted: Array<String>, key: String): Int {
        var lo = 0
        var hi = sorted.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (sorted[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Дописывание с опечаткой в уже набранной части: «сигод» → «сегодня», «прмв» → «привет», «освабод» → «освободить».
     * Перебираются правдоподобные варианты набранного (соседняя или похожая на слух буква, перестановка, лишняя и
     * пропущенная буква), и для каждого берутся самые частые слова с таким началом. Точные продолжения сюда не входят.
     */
    private fun fuzzyCompletions(lower: String, lang: KeyboardLanguage, prev: String, touches: List<KeyTouch?>?, limit: Int): List<Candidate> {
        val d = dictFor(lang) ?: return emptyList()
        val n = lower.length
        if (n < 3 || n > 16 || lower.any { !it.isLetter() }) return emptyList()
        checkCancelled()
        val variants = LinkedHashSet<String>()
        val chars = lower.toCharArray()
        for (i in chars.indices) {
            val a = chars[i]
            for (c in plausibleKeys(lang, a, null)) {
                chars[i] = c
                variants += String(chars)
            }
            chars[i] = a
        }
        for (i in 0 until n - 1) if (chars[i] != chars[i + 1]) {
            val t = chars[i]; chars[i] = chars[i + 1]; chars[i + 1] = t
            variants += String(chars)
            chars[i + 1] = chars[i]; chars[i] = t
        }
        if (n >= 4) {
            for (i in 0 until n) variants += lower.removeRange(i, i + 1)
            val letters = lang.keyPositions.keys.filter { it.isLetter() }
            for (i in 1 until n) for (c in letters) variants += lower.substring(0, i) + c + lower.substring(i)
        }
        variants.remove(lower)
        val best = HashMap<String, Candidate>()
        val maxCost = Typo.fuzzyMaxEdit
        var checked = 0
        for (v in variants) {
            if (checked++ and 31 == 0) checkCancelled()
            var i = lowerBound(d.sorted, v)
            if (i >= d.sorted.size || !d.sorted[i].startsWith(v)) continue
            // два самых частых слова с таким началом
            var w1: String? = null; var r1 = Int.MAX_VALUE
            var w2: String? = null; var r2 = Int.MAX_VALUE
            var seen = 0
            while (i < d.sorted.size && seen < 400) {
                val w = d.sorted[i++]
                if (!w.startsWith(v)) break
                seen++
                if (w.startsWith(lower)) continue
                val r = d.rank[w] ?: continue
                if (r < r1) { w2 = w1; r2 = r1; w1 = w; r1 = r } else if (r < r2) { w2 = w; r2 = r }
            }
            if (w1 == null) continue
            val cost = editCost(lang, lower, v, maxCost, touches)
            if (cost > maxCost) continue
            for ((w, r) in listOf(w1 to r1, w2 to r2)) {
                if (w == null) continue
                val score = cost + Typo.fuzzyExtra + freqCost(r) - userBonus(lang, w) - contextBonus(lang, prev, w)
                val old = best[w]
                if (old == null || score < old.score) best[w] = Candidate(w, cost, score, r)
            }
        }
        checkCancelled()
        return best.values.sortedBy { it.score }.take(limit)
    }

    /** Цена того, что набранное — не опечатка, а слово, которого нет в словаре (имя, сленг, новое слово). */
    private fun keepCost(len: Int, normal: Boolean): Float =
        (if (normal) Typo.keepNormal else Typo.keepSafe) + Typo.keepPerChar * max(0, len - 4)

    /**
     * Автоисправление незнакомого слова: лучший вариант по сумме «цена опечатки + редкость − контекст»,
     * если он вероятнее, чем «это не опечатка, а незнакомое слово». Касания учитываются — промах у края
     * клавиши исправляется уверенно, а точное попадание почти никогда.
     */
    private fun correctionLower(
        lower: String,
        lang: KeyboardLanguage,
        strength: String,
        prev: String,
        touches: List<KeyTouch?>?,
        allowRare: Boolean
    ): Correction? {
        if (lower.length < 2 || !lower.all(::isWordChar)) return null
        if (!lang.autoCorrect || !hasDictionary(lang)) return null
        val normal = strength == "NORMAL"
        val hasTouch = touches?.any { it != null } == true
        val len = lower.length
        // короткие слова часто сленг и сокращения («спс», «оч»): без данных о касаниях их не трогаем
        if (len == 2 && (!normal || !hasTouch)) return null
        if (len == 3 && !normal && !hasTouch) return null
        var keep = keepCost(len, normal)
        // двухбуквенное — только явный промах мимо очень частого слова («мв» → «мы»)
        if (len == 2) keep -= 3.5f
        // набранное — начало частого слова («сег…одня», «пом…ощь»): скорее слово не дописали или сократили, чем
        // промахнулись мимо другого («все», «по»). Такое исправление должно быть намного убедительнее обычного
        // Исправление в другое слово должно быть не менее вероятным, чем лучшее продолжение набранного
        val unfinished = unfinishedScore(lower, lang, prev).let { if (it == Float.MAX_VALUE) it else it + Typo.prefixSlack }
        val displaced = normal && len >= 4 &&
            touches != null && touches.all { it != null } && touches.any { it != null && max(abs(it.dx), abs(it.dy)) > 0.1f }
        val neural = displaced && (lang.baseId == "ru" || lang.baseId == "en")
        val all = nearWords(lower, lang, keep + 1f, 4, prev, touches, multiTouch = displaced)
            .filter { if (len == 2) it.word.length == 2 && it.rank < 400 else true }
        // Normal edits search the frequent lexicon. For a long Russian word
        // without a convincing match, check the compact dictionary for exactly
        // one internal edit, never a guessed ending.
        if (allowRare && normal && (lang.baseId == "ru" || lang.baseId == "en") && len in 6..20 && unfinished > keep + 1f &&
            (all.isEmpty() || all.first().score > keep + 0.5f || all.first().cost > Typo.del) &&
            touches != null && touches.size == len && touches.all { it != null } &&
            userCount(lang, lower) == 0 && !isPersonal(lang, lower)) {
            val dict = dictFor(lang)
            val index = dict?.rare?.edges
            if (index != null) {
                // Only an actual one-key alternative competes with the
                // packed spelling. A remote two-edit match is not a tie.
                val best = all.firstOrNull()?.takeIf { it.cost <= Typo.del }
                val clear = best == null || all.size == 1 || all[1].score - best.score >= 1.5f
                val match = index.uniqueEdit(lower, best?.word) { i, c ->
                    clear && adjacent(lang, lower[i], c) &&
                        subCost(lang, lower[i], c, touches[i]) <= 0.55f / (Typo.sigmaX * Typo.sigmaX)
                }
                if (match != null && match !in dict.names && !RareWords.looksLikeNoise(match)) {
                    return Correction(match, len >= 8)
                }
            }
            if (len >= 7 && (all.isEmpty() || all.first().cost > Typo.swap + 0.5f || all.first().score > keep + 0.5f)) {
                val swapped = dict?.rare?.uniqueSwap(lower)
                if (swapped != null && swapped !in dict.names) {
                    return Correction(swapped, len >= 8)
                }
            }
        }
        // Даже выученная пара не должна превращать larer в are ценой
        // удаления двух разных букв. Удвоения по-прежнему стоят дешевле.
        val eligible = all.filter {
            val dropsTwo = it.word.length <= len - 2 && it.cost >= 2 * Typo.delNeighbor
            !dropsTwo && (it.word.startsWith(lower) || it.score <= unfinished)
        }
        // Только для полного ряда реальных касаний. Известные слова, имена,
        // осторожный режим и таблица явных опечаток проходят отдельными путями.
        val cands = if (neural) {
            eligible.map { c ->
                val logit = TypingWeights.tap.score(tapFeatures(lower, c, touches, lang.baseId == "en"))
                val adjustment = when {
                    logit > 0f -> min(logit * 1.0f, 3.6f)
                    c.cost <= Typo.ins -> 0f
                    c.word.length == len && c.cost < Typo.subFar -> 0f
                    else -> max(logit * 0.35f, -2f)
                }
                Candidate(c.word, c.cost, c.score - adjustment, c.rank)
            }.sortedBy { it.score }
        } else eligible
        val best = cands.firstOrNull()
        val split = splitWords(lower, lang, normal, prev)
        if (split != null && split.second <= min(keep, unfinished) && (best == null || split.second < best.score)) return Correction(split.first)
        if (best == null) {
            // Tier-2 deep search: для длинных неизвестных слов с невозможным триграмом ищем 2-edit
            // (1 удаление + 1 правка / свёрнутый повтор: «neccessary»→«necessary», «dissapear»→«disappear», «будующее»→«будущее»)
            val dict = dictFor(lang)
            val rareEdges = dict?.rare?.edges
            val blockedByRare = rareEdges != null && rareEdges.hasAdjacentNeighbor(lower) { a, b -> adjacent(lang, a, b) }
            if (normal && !blockedByRare && (lang.baseId == "ru" || lang.baseId == "en") && len in 7..22 &&
                unfinished > keep + 1.5f && (rareEdges == null || rareEdges.support(lower) <= 1)) {
                val deep = deepTwoEdit(lower, lang, prev, touches, keep)
                if (deep != null) return Correction(deep, false)
            }
            // Tier-2B: когда основной словарь ничего не нашёл, проверяем редкий словарь на удвоенные буквы
            if (allowRare && normal && !blockedByRare && (lang.baseId == "ru" || lang.baseId == "en") && len in 7..22 &&
                unfinished > keep + 1f && touches != null && touches.size == len && touches.all { it != null } &&
                userCount(lang, lower) == 0 && !isPersonal(lang, lower)) {
                val spell = rareEdges?.uniqueSpellingEdit(lower, 135_000)
                if (spell != null && spell !in dict.names && !RareWords.looksLikeNoise(spell)) {
                    return Correction(spell, false)
                }
            }
            return null
        }
        val second = cands.getOrNull(1)
        val clearWinner = second == null || second.score - best.score >= 1.5f
        // У длинного слова без близкого конкурента не отбрасываем единственную
        // недорогую правку лишь из-за сравнительно низкой частоты в словаре.
        if (normal && len >= 4 && clearWinner && !best.word.startsWith(lower)) {
            // Несколько касаний у границы чаще означают быстрый набор с промахами.
            // Для аккуратно набранных неизвестных слов порог остаётся строгим.
            val edges = touches?.count { it != null && (abs(it.dx) >= 0.35f || abs(it.dy) >= 0.35f) } ?: 0
            if (edges >= 2 && best.word.length >= len - 1) keep += 2.3f
            else if (best.cost <= Typo.ins && (edges > 0 || best.cost == Typo.swap)) keep += 1.5f
        }
        // The small language packs often contain only inflected forms of a
        // less frequent stem. Accept an isolated internal edit with complete
        // key evidence, but do not complete prefixes or infer an ending.
        val packLanguage = lang.baseId != "ru" && lang.baseId != "en"
        if (normal && packLanguage && allowRare && len in 6..18 && best.score > keep &&
            best.score <= keep + 2.25f && clearWinner && unfinished > best.score + 1f &&
            touches != null && touches.size == len && touches.all { it != null } &&
            best.word.first() == lower.first() && best.word.last() == lower.last() &&
            !best.word.startsWith(lower) && best.word !in dictFor(lang)?.names.orEmpty()) {
            val oneEdit = when (best.word.length - len) {
                1 -> singleOmission(lower, best.word)
                0 -> {
                    val i = lower.indices.firstOrNull { lower[it] != best.word[it] } ?: return null
                    val swap = i + 1 < len && lower[i] == best.word[i + 1] && lower[i + 1] == best.word[i] &&
                        lower.regionMatches(i + 2, best.word, i + 2, len - i - 2)
                    swap || (best.cost <= 0.55f / (Typo.sigmaX * Typo.sigmaX) &&
                        adjacent(lang, lower[i], best.word[i]) &&
                        lower.regionMatches(i + 1, best.word, i + 1, len - i - 1))
                }
                else -> false
            }
            if (oneEdit) return Correction(best.word)
        }
        var internalMiss = false
        // A single adjacent-key miss in a long word can still be clear
        // when the user hit the centre of the wrong key. A second plausible
        // spelling, a prefix or a known word must never use this allowance.
        if (normal && len >= 5 && hasTouch && best.rank < 15_000 && best.score > keep &&
            len == best.word.length && unfinished > best.score + 1f) {
            // Allow for rounding of key bounds by a few pixels. For a horizontal
            // neighbour the spatial cost is (0.5 ± dx) / sigmaX². Apply the same
            // tolerance to the runner-up margin and to the keep threshold.
            val variance = Typo.sigmaX * Typo.sigmaX
            val rounding = max(0f, best.cost - 0.5f / variance)
            val i = lower.indices.firstOrNull { lower[it] != best.word[it] }
            if (i != null && i in 1 until lower.lastIndex && best.cost <= 0.55f / variance &&
                (second == null || second.score - best.score + rounding >= 1.5f) &&
                touches?.getOrNull(i) != null && adjacent(lang, lower[i], best.word[i]) &&
                lower.regionMatches(i + 1, best.word, i + 1, len - i - 1)) {
                keep += 1.25f + rounding
                internalMiss = best.rank < 3000 && keep - best.score >= 0.35f
            }
        }
        if (best.score > keep) {
            // Tier-2: строгий орфографический и 2-edit резерв — срабатывает ТОЛЬКО если Tier-1
            // вернул бы null, и только если слово не совпадает в 1 соседнем нажатии с редким словом.
            val dict = dictFor(lang)
            val rareEdges = dict?.rare?.edges
            val blockedByRareNeighbor = rareEdges != null && rareEdges.hasAdjacentNeighbor(lower) { a, b -> adjacent(lang, a, b) }
            val typedSupport = rareEdges?.support(lower) ?: 0
            if (normal && !blockedByRareNeighbor && (lang.baseId == "ru" || lang.baseId == "en") && len >= 6 &&
                !best.word.startsWith(lower) && unfinished > best.score + 1.5f &&
                (second == null || second.score - best.score >= 2.0f)) {
                val collapsedSame = collapseRepeats(lower) == collapseRepeats(best.word)
                val ruParticiple = lang.baseId == "ru" && ((best.word.endsWith("нно") && lower.endsWith("но")) ||
                    (best.word.endsWith("нна") && lower.endsWith("на")) || (best.word.endsWith("нны") && lower.endsWith("ны")))
                val isMissingDouble = collapsedSame && best.word.length > len && best.rank < 55_000 && !ruParticiple
                val isExtraSpellingDouble = collapsedSame && best.word.length < len && len >= 8 && best.rank < 20_000 && run {
                    val allowed = if (lang.baseId == "en") "clmnprsfbgd" else "нслмпкфрбгжз"
                    (1..(len - 3)).any { k -> lower[k] == lower[k + 1] && lower[k] in allowed }
                }
                val isDoubleOnly = isMissingDouble || isExtraSpellingDouble
                // Только внутренняя фонетическая замена (не первая и не последняя буква!) при редком/невозможном триграме
                val singleMismatch = if (len == best.word.length) {
                    var pos = -1
                    for (k in 0 until len) {
                        if (lower[k] != best.word[k]) {
                            if (pos >= 0) { pos = -2; break }
                            pos = k
                        }
                    }
                    pos
                } else -1
                val isInternalSound = singleMismatch in 1 until (len - 1) &&
                    best.cost <= Typo.subSound + 0.05f &&
                    soundAlike(lower[singleMismatch], best.word[singleMismatch]) &&
                    best.rank < 25_000 && best.score <= keep + 2.5f &&
                    (typedSupport <= 1 || (best.rank < 8_000 && (second == null || second.score - best.score >= 3.0f) &&
                        ((lang.baseId == "ru" && ((lower[singleMismatch] == 'а' && best.word[singleMismatch] == 'о') ||
                            (lower[singleMismatch] == 'о' && best.word[singleMismatch] == 'а') ||
                            (lower[singleMismatch] == 'и' && best.word[singleMismatch] == 'е') ||
                            (lower[singleMismatch] == 'е' && best.word[singleMismatch] == 'и'))) ||
                        (lang.baseId == "en" && lower[singleMismatch] in "aeiou" && best.word[singleMismatch] in "aeiou"))))
                // Истинный 2-edit: только при редком/невозможном триграме (защита от валидных редких слов «убавляет», «устоялась»)
                val isTrueTwoEdit = abs(len - best.word.length) == 2 ||
                    (len == best.word.length && singleMismatch == -2) ||
                    best.cost > Typo.del + 0.2f
                val isClearTwoEdit = isTrueTwoEdit && typedSupport <= 1 && len >= 7 && best.rank < 25_000 &&
                    best.cost <= 8.5f && best.score <= keep + 3.2f && lower.first() == best.word.first() &&
                    (second == null || second.score - best.score >= 2.5f)
                val tier2Accept = isDoubleOnly || isInternalSound || isClearTwoEdit
                if (tier2Accept && !(lang.baseId == "ru" && best.word.endsWith("ться") && lower.endsWith("тся"))) {
                    return Correction(best.word, isMissingDouble && best.rank < 20_000)
                }
            }
            // Tier-2 deep 2-edit fallback («neccessary»→«necessary», «dissapear»→«disappear»):
            // только когда среди 1-edit кандидатов ничего нет (не перебиваем отклонённые Tier-1 1-edit совпадения!)
            if (normal && !blockedByRareNeighbor && (lang.baseId == "ru" || lang.baseId == "en") && len in 7..22 &&
                best.cost > Typo.del + 0.2f && unfinished > keep + 1.5f && typedSupport <= 1) {
                val deep = deepTwoEdit(lower, lang, prev, touches, keep)
                if (deep != null) return Correction(deep, false)
            }
            // Tier-2B: единственная удвоенная согласная в редком словаре (ru_more / en_more)
            if (allowRare && normal && !blockedByRareNeighbor && (lang.baseId == "ru" || lang.baseId == "en") && len in 7..22 &&
                unfinished > keep + 1f && touches != null && touches.size == len && touches.all { it != null } &&
                userCount(lang, lower) == 0 && !isPersonal(lang, lower)) {
                val spell = rareEdges?.uniqueSpellingEdit(lower, 135_000)
                if (spell != null && spell !in dict.names && !RareWords.looksLikeNoise(spell)) {
                    return Correction(spell, false)
                }
            }
            return null
        }
        // «Делат» can be an unfinished infinitive or a missing vowel in
        // «делает». Do not choose an ending by frequency alone.
        if (lang.baseId == "ru" && len >= 5 && lower.endsWith('т') && best.word == lower + "ь" &&
            ambiguousVerbEnding(lower, lang) && !strongContinuation(lang, prev, best.word)) return null
        // Последняя буква может быть окончанием редкой формы (например,
        // «организмам»). При точном нажатии не отбрасываем её без контекста.
        if (lang.baseId == "ru" && len >= 5 && best.word.length == len - 1 &&
            lower.startsWith(best.word) && lower.last() != best.word.last() &&
            contextBonus(lang, prev, best.word) < 1f) {
            val end = touches?.lastOrNull()
            if (end != null && abs(end.dx) < 0.3f && abs(end.dy) < 0.3f) return null
        }
        // дописывание наугад: «зна» может быть и «знаю», и «знал», и «знак» — не выбираем за человека
        if (best.word.startsWith(lower) && cands.any { it !== best && it.word.startsWith(lower) && it.score - best.score < Typo.extAmbiguous }) return null
        // Частотность сама по себе не разрешает ничью. У короткого обрывка
        // без контекста не угадываем пропущенную букву.
        val margin = when {
            !normal -> Typo.ambiguousSafe
            // A small frequency table alone cannot reliably select a missing letter.
            // Retain clear swaps and use fresh context or off-centre taps when present.
            lang.baseId != "ru" && lang.baseId != "en" && !displaced &&
                best.cost != Typo.swap && contextBonus(lang, prev, best.word) < 1f -> 1.25f
            hasTouch && best.cost <= 1f -> 0.15f
            else -> 0.4f
        }
        if (second != null && second.score - best.score < margin &&
            !strongContinuation(lang, prev, best.word)) return null
        if (len <= 3 && best.word.startsWith(lower) && contextBonus(lang, prev, best.word) < 1f) return null
        // уверенное исправление — его не отменяет системная проверка (включая явные 1-буквенные
        // опечатки в частых словах вроде «дривет» → «привет», которые MIUI/HyperOS spellchecker иногда пропускает)
        val confident = clearWinner && (
            keep - best.score >= 3f ||
                (len >= 4 && best.rank < 3000 && keep - best.score >= 0.35f)
            )
        return Correction(best.word, confident || internalMiss || strongContinuation(lang, prev, best.word))
    }

    /**
     * Глубокий поиск 2-edit орфографических ошибок («neccessary»→«necessary», «dissapear»→«disappear», «tommorrow»→«tomorrow»)
     * через 1-delete + SymSpell/collapsed: вызывается ТОЛЬКО когда Tier-1 вернул null и у слова невозможный триграм.
     */
    private fun deepTwoEdit(
        lower: String,
        lang: KeyboardLanguage,
        prev: String,
        touches: List<KeyTouch?>?,
        keep: Float
    ): String? {
        val d = dictFor(lang) ?: return null
        val len = lower.length
        val idx = HashSet<Int>(32)
        for (i in 1 until len) {
            val del = lower.removeRange(i, i + 1)
            d.similar(del, idx)
            d.lookupCollapsed(del, idx)
        }
        val col = collapseRepeats(lower)
        if (col != lower && col.length >= 5) {
            for (i in 1 until col.length) d.similarNear(col.removeRange(i, i + 1), idx)
        }
        if (idx.isEmpty()) return null
        val maxCost = 8.6f
        val p = prev.trim().lowercase()
        var b1: Candidate? = null
        var b2: Candidate? = null
        for (i in idx) {
            if (i >= 18_000) continue
            val w = d.words[i]
            if (w == lower || abs(w.length - len) > 2 || w.first() != lower.first() || w.last() != lower.last() || w.startsWith(lower)) continue
            val cost = editCost(lang, lower, w, maxCost, touches)
            if (cost > maxCost) continue
            val score = cost + freqCost(i) - userBonus(lang, w) - contextBonus(lang, p, w)
            if (b1 == null || score < b1.score) {
                b2 = b1
                b1 = Candidate(w, cost, score, i)
            } else if (b2 == null || score < b2.score) {
                b2 = Candidate(w, cost, score, i)
            }
        }
        val best = b1 ?: return null
        if (best.score > keep + 2.4f) return null
        if (b2 != null && b2.score - best.score < 2.8f) return null
        if (lang.baseId == "ru" && best.word.endsWith("ться") && lower.endsWith("тся")) return null
        return best.word
    }

    /**
     * Слово есть в словаре, но редкое, а палец явно промахнулся мимо частого соседа («люби» в центре «д»).
     * Срабатывает только при данных о касаниях и только если вы сами это слово никогда не набирали.
     */
    private fun rareWordFix(
        lower: String,
        lang: KeyboardLanguage,
        strength: String,
        prev: String,
        touches: List<KeyTouch?>?
    ): Correction? {
        if (touches == null || touches.none { it != null } || lower.length < 2) return null
        if (!lang.autoCorrect || !hasDictionary(lang) || userCount(lang, lower) > 0 || isPersonal(lang, lower)) return null
        if (lower.any { !it.isLetter() }) return null
        val d = dictFor(lang) ?: return null
        val r = d.rankOf(lower).takeIf { it >= 0 } ?: return null
        val normal = strength == "NORMAL"
        // Короткие 2-буквенные «мусорные» слоги в редком словаре субтитров («га», «нв», «ti»):
        // исправляем ТОЛЬКО в NORMAL при явном касании на границе супер-частой клавиши (rank < 250, subCost <= 0.9f).
        if (lower.length == 2) {
            if (!normal || (lang.baseId != "ru" && lang.baseId != "en") || r < 40_000 || contextBonus(lang, prev, lower) > 0f) return null
            val c2 = nearWords(lower, lang, 1.0f, 2, prev, touches)
            val b2 = c2.firstOrNull() ?: return null
            if (b2.word.length == 2 && b2.rank < 250 && b2.cost <= 0.9f &&
                (c2.size < 2 || c2[1].score - b2.score >= 1.2f)) {
                return Correction(b2.word, false)
            }
            return null
        }
        if (r < (if (normal) Typo.knownMinRank else Typo.knownMinRank * 2)) return null
        val margin = if (normal) Typo.knownMargin else Typo.knownMargin + 1.5f
        val keep = freqCost(r) - contextBonus(lang, prev, lower)
        val checkOmission = normal && r >= 100_000 && lower.length >= 6 &&
            touches.size == lower.length && touches.all { it != null }
        // With no context or displaced taps, do not overwrite a valid
        // spelling just because a different accent is more frequent.
        if (lang.baseId != "ru" && lang.baseId != "en" && prev.isEmpty() &&
            touches.all { it != null && max(abs(it.dx), abs(it.dy)) < 0.25f }) return null
        val candidates = nearWords(lower, lang, keep - margin, 2, prev, touches)
        val best = candidates.firstOrNull()
        if (best != null) {
            val shortRareBorder = normal && lower.length == 3 && r >= 45_000 && best.word.length == 3 &&
                best.rank < 600 && best.cost <= 2.3f && contextBonus(lang, prev, lower) == 0f
            val rejectCommon = (lang.baseId == "ru" && lower.endsWith('т') && best.word == lower + "ь" &&
                !strongContinuation(lang, prev, best.word)) ||
                (lower.length <= 3 && !shortRareBorder && best.cost > 1f && best.cost != Typo.swap && contextBonus(lang, prev, best.word) < 1f) ||
                (lower.length == best.word.length && best.cost < Typo.swap &&
                    lower.indices.count { lower[it] != best.word[it] } > 1 && !strongContinuation(lang, prev, best.word)) ||
                (candidates.size > 1 && candidates[1].score - best.score < (if (normal) 0.4f else Typo.ambiguousSafe) &&
                    !strongContinuation(lang, prev, best.word))
            if (!rejectCommon) {
                // Субтитры содержат и редкие варианты с пропущенным повтором (helo).
                val missingDouble = normal && lower.length >= 4 && best.rank < 1000 &&
                    best.word.length == lower.length + 1 && best.cost == Typo.insDouble
                if (keep - best.score >= margin - (if (missingDouble) 0.5f else 0f)) {
                    // Subtitle dictionaries can contain misspellings too. Retain the local
                    // choice against a system "known" verdict only for a clear internal
                    // omission with a very large frequency gap and no competing spelling.
                    val omission = checkOmission && best.rank < 350 && best.cost <= Typo.ins &&
                        !best.word.startsWith(lower) && !best.word.endsWith(lower) && singleOmission(lower, best.word) &&
                        best.word !in d.names && keep - best.score >= 4f && contextBonus(lang, prev, lower) == 0f &&
                        (candidates.size < 2 || candidates[1].score - best.score >= 2.5f)
                    return Correction(best.word, omission)
                }
            }
        }
        // Глубокий хвост субтитров (ru_more / en_more) содержит частые опечатки («accomodate», «occured», «recieve», «коментарий»).
        // Исправляем только однозначные внутренние опечатки с огромным перевесом частоты и без контекста в пользу опечатки.
        val tailFloor = if (lang.baseId == "en") 45_000 else 85_000
        if (normal && (lang.baseId == "ru" || lang.baseId == "en") && r >= tailFloor && lower.length >= 6 &&
            contextBonus(lang, prev, lower) == 0f) {
            val tailCands = nearWords(lower, lang, Typo.subSound + 0.1f, 2, prev, touches)
            val tb = tailCands.firstOrNull() ?: return null
            val rareEdges = d.rare?.edges
            if (tb.rank < 15_000 && tb.word !in d.names && !tb.word.startsWith(lower) &&
                (tailCands.size < 2 || tailCands[1].score - tb.score >= 2.2f)) {
                val isMissingTailDouble = tb.word.length > lower.length &&
                    collapseRepeats(lower) == collapseRepeats(tb.word) &&
                    !(lang.baseId == "ru" && ((tb.word.endsWith("нно") && lower.endsWith("но")) ||
                        (tb.word.endsWith("нна") && lower.endsWith("на")) ||
                        (tb.word.endsWith("нны") && lower.endsWith("ны"))))
                val isInternalSwap = tb.rank < 10_000 && tb.word.length == lower.length &&
                    tb.cost <= Typo.swap + 0.05f && lower.first() == tb.word.first() && lower.last() == tb.word.last() &&
                    (tailCands.size < 2 || tailCands[1].score - tb.score >= 2.5f)
                val isZeroTrigramTypo = rareEdges != null && rareEdges.support(lower) == 0 && rareEdges.support(tb.word) >= 3 &&
                    tb.rank < 12_000 && tb.cost <= Typo.subSound + 0.05f &&
                    lower.first() == tb.word.first() && lower.last() == tb.word.last()
                val deepTail = r >= (if (lang.baseId == "en") 65_000 else 115_000)
                val isDeepInternalOmission = deepTail && lower.length >= 7 && tb.rank < 3_500 &&
                    tb.cost <= Typo.ins + 0.05f && singleOmission(lower, tb.word) &&
                    lower.first() == tb.word.first() && lower.last() == tb.word.last() &&
                    (tailCands.size < 2 || tailCands[1].score - tb.score >= 3.0f)
                val isDeepVowelSub = deepTail && lower.length >= 7 && tb.rank < 3_500 &&
                    tb.word.length == lower.length && tb.cost <= Typo.subSound + 0.05f &&
                    lower.first() == tb.word.first() && lower.last() == tb.word.last() &&
                    (tailCands.size < 2 || tailCands[1].score - tb.score >= 3.0f) && run {
                        var pos = -1
                        for (k in 1 until lower.length - 1) {
                            if (lower[k] != tb.word[k]) {
                                if (pos >= 0) { pos = -2; break }
                                pos = k
                            }
                        }
                        pos > 0 && if (lang.baseId == "en") {
                            lower[pos] in "aeiou" && tb.word[pos] in "aeiou" && soundAlike(lower[pos], tb.word[pos])
                        } else {
                            (lower[pos] == 'а' && tb.word[pos] == 'о') || (lower[pos] == 'о' && tb.word[pos] == 'а') ||
                                (lower[pos] == 'е' && tb.word[pos] == 'и') || (lower[pos] == 'и' && tb.word[pos] == 'е')
                        }
                    }
                if ((isMissingTailDouble || isInternalSwap || isZeroTrigramTypo || isDeepInternalOmission || isDeepVowelSub) &&
                    !(lang.baseId == "ru" && tb.word.endsWith("ться") && lower.endsWith("тся"))) {
                    return Correction(tb.word, isMissingTailDouble && tb.rank < 5_000)
                }
            }
        }
        return null
    }

    /**
     * Одна буква, которая словом не бывает («т» между словами): палец промахнулся мимо соседней «и».
     * Только активный режим и только если касание было у границы с этой буквой.
     */
    private fun singleLetterFix(clean: String, lang: KeyboardLanguage, strength: String, touch: KeyTouch?): String? {
        if (strength != "NORMAL" || touch == null || !lang.autoCorrect || !hasDictionary(lang)) return null
        val c = clean[0]
        val lower = c.lowercaseChar()
        if (!lower.isLetter() || singleLetterWord(lang, lower.toString())) return null
        if (isRejected(uKey(lang, lower.toString()))) return null
        val singles = when (lang.baseId) {
            "ru" -> RU_SINGLE.map { it[0] }
            "en" -> listOf('a', 'i')
            else -> return null
        }
        val best = singles.minByOrNull { subCost(lang, lower, it, touch) } ?: return null
        if (subCost(lang, lower, best, touch) > 2.5f) return null
        return if (c.isUpperCase() || (lang.baseId == "en" && best == 'i')) best.uppercase() else best.toString()
    }

    /** Исправление из таблицы частых ошибок (встроенной и из словаря языка). */
    // A hyphen is not a key on the letter layout. A repeated raw spelling
    // must not acquire a cheaper, identical path than the standard form.
    private val hyphenated by lazy {
        ruTypos.filter { (raw, correct) -> '-' in correct && correct.replace("-", "") == raw }
    }

    private fun glideSpelling(lang: KeyboardLanguage, word: String): String {
        if (lang.baseId != "ru") return word
        val standard = hyphenated[word] ?: return word
        return if (isPersonal(lang, word)) word else standard
    }

    private fun rawTypoFix(lang: KeyboardLanguage, lower: String): String? =
        when (lang.baseId) {
            "ru" -> ruTypos[lower]
            "en" -> enTypos[lower]
            else -> null
        } ?: dictFor(lang)?.typos?.get(lower)

    private fun hyphenFix(lang: KeyboardLanguage, lower: String): String? {
        if (lang.baseId != "ru") return null
        val d = dictFor(lang) ?: return null
        // Если слитная форма уже есть в основном словаре («чтобы», «онлайн»), не подменяем её дефисной.
        if (d.rank.containsKey(lower)) return null
        val matches = d.hyphenMatches(lower)
        if (matches.isEmpty()) return null
        val best = matches[0]
        if (best >= 20_000) return null
        return d.words[best]
    }

    private fun typoFix(lang: KeyboardLanguage, lower: String): String? {
        val fix = rawTypoFix(lang, lower) ?: hyphenFix(lang, lower) ?: return null
        if (learned(lang, lower) || isPersonal(lang, lower)) return null
        return fix
    }

    fun autoCorrectionFor(
        word: String,
        lang: KeyboardLanguage,
        strength: String = "SAFE",
        previous: String = "",
        touches: List<KeyTouch?>? = null,
        previous2: String = ""
    ): String? = correctionForCommit(word, lang, strength, previous, touches, previous2).text

    // Один и тот же ограниченный расчёт до и во время пробела. Здесь нет
    // чтения поля и запуска NeuralLM, даже если полный прогноз уже готов.
    internal fun correctionForCommit(
        word: String, lang: KeyboardLanguage, strength: String, previous: String,
        touches: List<KeyTouch?>?, previous2: String
    ): Correction {
        return try {
            prev2Local.set(lookupForm(previous2.trim(), lang))
            autoCorrection(word, lang, strength, previous, touches) ?: Correction(null)
        } finally {
            contextRowsLocal.remove()
            prev2Local.remove()
            useNeuralInContextLocal.remove()
        }
    }

    // Проверка отдельного слова не видит фразы, например «я очень рад».
    private fun strongContinuation(lang: KeyboardLanguage, prev: String, word: String): Boolean {
        if (prev.isEmpty() || prev2Local.get().isNullOrEmpty()) return false
        val rows = contextRows(lang, prev)
        return word in rows.curatedTri.orEmpty() || (rows.tri?.cost(word) ?: -1f) in 0f..3f
    }

    // В субтитрах склейки попали даже в основной словарь. Для известных
    // слов рассматриваем только частые разговорные пары из ручного списка.
    private fun joinedPhrases(bigrams: Map<String, List<String>>, starts: String) = buildMap {
        for (first in starts.split(' ')) for (second in bigrams[first].orEmpty()) {
            if (first.length + second.length >= 5) put(first + second, "$first $second")
        }
    }

    private val ruJoined = joinedPhrases(ruBigrams, "как у не почему где когда что я ты вы мы")
    private val enJoined = joinedPhrases(enBigrams, "how see are you i what when why we they can let tell do")

    private fun joinedFix(lang: KeyboardLanguage, lower: String, prev: String): String? {
        val phrase = when (lang.baseId) {
            "ru" -> ruJoined[lower]
            "en" -> enJoined[lower]
            else -> null
        } ?: return null
        val dict = dictFor(lang) ?: return null
        if (dict.rankOf(lower) < 15_000 || userCount(lang, lower) > 0 || isPersonal(lang, lower)) return null
        if (prev.isNotEmpty() && contextBonus(lang, prev, lower) > 0f) return null
        return phrase
    }

    private val ambiguousEnglish = setOf("cant", "wont", "lets", "goodnight", "incase")

    // Normalize only for lookup. A known equivalent spelling stays exactly as typed.
    internal fun lookupForm(word: String, lang: KeyboardLanguage): String {
        val code = lang.dict ?: lang.id
        val lower = if (code == "tr" || code == "az") {
            word.replace('I', 'ı').replace('İ', 'i').lowercase()
        } else word.lowercase()
        if (lower.all { it.code < 128 }) return lower
        val unified = lower.replace('’', '\'').replace('ʼ', '\'')
        val normalized = if (unified.any { Character.getType(it) == Character.NON_SPACING_MARK.toInt() })
            java.text.Normalizer.normalize(unified, java.text.Normalizer.Form.NFC) else unified
        return Dictionaries.normalizeWord(code, normalized)
    }

    private fun protectedSpelling(clean: String, lower: String, lang: KeyboardLanguage): Boolean {
        if (clean.drop(1).any { it.isUpperCase() }) return true
        // Mixed scripts are often names or identifiers. Do not repair them across alphabets.
        var script: Character.UnicodeScript? = null
        for (c in lower) {
            if (!c.isLetter() || c == 'ʼ') continue
            val current = Character.UnicodeScript.of(c.code)
            if (current == Character.UnicodeScript.COMMON || current == Character.UnicodeScript.INHERITED) continue
            if (script != null && current != script) return true
            script = current
        }
        val dict = dictFor(lang)
        if (lower in dict?.names.orEmpty()) return true
        return when (lang.baseId) {
            "ru" -> lower.any { it.isLetter() && !isCyrillic(it) } ||
                ('ё' in lower && dict != null && dict.rankOf(lower.replace('ё', 'е')) >= 0)
            "en" -> lower.any { isCyrillic(it) } || lower in ambiguousEnglish
            else -> false
        }
    }

    // В таблице может оказаться удаление удвоенной буквы (hellp → help).
    // Попадание у границы соседней клавиши даёт более точное свидетельство (hello).
    private fun deletionAlternative(
        lower: String, fix: String, lang: KeyboardLanguage, prev: String, touches: List<KeyTouch?>?
    ): String? {
        if (touches == null || lower.length < 5 || lower.length != fix.length + 1) return null
        val d = dictFor(lang) ?: return null
        val next = if (prev.isEmpty()) null else contextRows(lang, prev).curatedTri
        var match: String? = null
        for (i in lower.indices) {
            val touch = touches[i] ?: continue
            if (next == null && max(abs(touch.dx), abs(touch.dy)) < 0.4f) continue
            for (key in plausibleKeys(lang, lower[i], touch)) {
                if (!adjacent(lang, lower[i], key)) continue
                val candidate = lower.replaceRange(i, i + 1, key.toString())
                if (subCost(lang, lower[i], key, touch) > 1f && candidate !in next.orEmpty()) continue
                if ((d.rank[candidate] ?: continue) >= 5000) continue
                if (match != null) return null
                match = candidate
            }
        }
        return match
    }

    private fun ambiguousVerbEnding(typed: String, lang: KeyboardLanguage): Boolean {
        val stem = typed.dropLast(1)
        return "еюияуа".any { isKnown(stem + it + 'т', lang) }
    }

    private fun singleOmission(typed: String, candidate: String): Boolean {
        if (candidate.length != typed.length + 1) return false
        var i = 0
        while (i < typed.length && typed[i] == candidate[i]) i++
        return candidate.regionMatches(i + 1, typed, i, typed.length - i)
    }

    // Short omissions often survive dictionary lookup as abbreviations. Use
    // them only with two fresh words, a single continuation and real key taps.
    private fun contextualOmission(
        lower: String, lang: KeyboardLanguage, prev: String, touches: List<KeyTouch?>?
    ): String? {
        if (lower.length !in 2..6 || prev.isEmpty() || prev2Local.get().isNullOrEmpty() ||
            touches == null || touches.size != lower.length || touches.any { it == null } ||
            !lower.all { it.isLetter() } || !lang.autoCorrect || !hasDictionary(lang)) return null
        val dict = dictFor(lang) ?: return null
        val sourceRank = dict.rankOf(lower)
        if (sourceRank in 0 until 4000 || userCount(lang, lower) > 0 || isPersonal(lang, lower)) return null
        if (sourceRank < 0 && isKnown(lower, lang)) return null
        val rows = contextRows(lang, prev)
        if (contextBonus(rows, lower) > 0f) return null
        var match: String? = null
        fun consider(w: String): Boolean {
            if (w == match || !singleOmission(lower, w) || !w.all { it.isLetter() }) return true
            val tri = rows.tri?.cost(w) ?: -1f
            val bi = rows.bi?.cost(w) ?: -1f
            val agreed = rows.curatedTri?.singleOrNull() == w && rows.curatedBi?.firstOrNull() == w
            // A dominant bigram or trigram can also resolve a rare abbreviation.
            val supported = tri in 0f..1.5f || bi in 0f..0.5f ||
                (sourceRank !in 0..50_000 && tri in 0f..2.5f && bi in 0f..5f)
            if (!agreed && !supported) return true
            if (dict.rankOf(w) !in 0..1200 || w in dict.names) return true
            if (match != null) return false
            match = w
            return true
        }
        for (w in rows.curatedTri.orEmpty()) if (!consider(w)) return null
        for (w in rows.tri?.words.orEmpty()) if (!consider(w)) return null
        rows.bi?.words?.firstOrNull()?.let { if (!consider(it)) return null }
        return match
    }

    private fun autoCorrection(
        word: String, lang: KeyboardLanguage, strength: String, previous: String, touches: List<KeyTouch?>?
    ): Correction? {
        val clean = word.trim()
        if (clean.length == 1) return singleLetterFix(clean, lang, strength, touches?.singleOrNull())?.let { Correction(it) }
        if (clean.length < 2 || clean.any { it.isDigit() } || clean.last() in "-'’ʼ") return null
        val lower = lookupForm(clean, lang)
        if (protectedSpelling(clean, lower, lang) || isRejected(uKey(lang, lower))) return null
        if (lower != clean.lowercase() && isKnown(lower, lang)) return null
        val t = touches?.takeIf { it.size == clean.length && it.size == lower.length }
        val prev = lookupForm(previous.trim(), lang)
        val typo = typoFix(lang, lower)
        if (typo == null && strength == "NORMAL" && clean == lower) {
            contextualOmission(lower, lang, prev, t)?.let { return Correction(it, true) }
        }
        val fix = when {
            typo != null -> {
                val alternative = if (strength == "NORMAL") deletionAlternative(lower, typo, lang, prev, t) else null
                Correction(alternative ?: typo, true)
            }
            isKnown(lower, lang) -> {
                if (clean.first().isUpperCase()) return null
                useNeuralInContextLocal.set(false)
                try {
                    val joined = if (strength == "NORMAL" && lang.autoCorrect) joinedFix(lang, lower, prev) else null
                    val knownFix = joined?.let { Correction(it, true) }
                        ?: rareWordFix(lower, lang, strength, prev, t)
                        ?: realWordFix(lower, lang, strength, prev, t)?.let { Correction(it) }
                    if (knownFix?.text != null && !knownFix.confident && strongContinuation(lang, prev, knownFix.text)) {
                        knownFix.copy(confident = true)
                    } else knownFix
                } finally {
                    useNeuralInContextLocal.set(true)
                }
            }
            else -> {
                useNeuralInContextLocal.set(true)
                correctionLower(lower, lang, strength, prev, t, allowRare = clean == lower)
            }
        }
        val text = fix?.text ?: return null
        if (lang.baseId == "ru" && lower != text && lower.replace('ё', 'е') == text.replace('ё', 'е')) return null
        if (clean.first().isUpperCase() && !fix.confident) return null
        return fix.copy(text = applyCase(properCase(lang, text), clean.first().isUpperCase(), false))
    }

    private fun properCase(lang: KeyboardLanguage, w: String): String =
        if (w in (dictFor(lang)?.names ?: emptySet())) w.replaceFirstChar { it.uppercase() } else w

    /**
     * Слово есть в словаре, но после предыдущего не встречается, а соседнее по клавишам — обычное продолжение
     * («хочу есть», набранное как «хочу ехть» ловит и без этого; здесь — «пишу» вместо «пищу»). Модель собрана по
     * книгам, отсутствие пары ещё не значит ошибку, поэтому условия строгие: только при данных о касаниях.
     */
    private fun realWordFix(lower: String, lang: KeyboardLanguage, strength: String, prev: String, touches: List<KeyTouch?>?): String? {
        if (strength != "NORMAL" || prev.isEmpty() || lower.length < 2 || touches == null || touches.none { it != null }) return null
        if (!lang.autoCorrect || userCount(lang, lower) > 0 || isPersonal(lang, lower) || userBigrams.containsKey("${lang.id}:$prev|$lower")) return null
        val d = dictFor(lang) ?: return null
        val lowerRank = d.rankOf(lower)
        val p2 = prev2Local.get().orEmpty()
        val triModel = d.trigrams
        val model = d.bigrams
        // Короткие и частые слова (rank < realWordMinRank, включая 2-буквенные «на/не», «in/is», «of/on»):
        // меняем ТОЛЬКО при явном касании на границе клавиши (editCost <= 0.85f — невозможно при точном нажатии!),
        // когда набранное слово не встречается после контекста, а соседнее — сверхвероятное продолжение.
        if (lower.length == 2 || lowerRank in 0 until Typo.realWordMinRank) {
            val prevBiCost = model?.cost(prev, lower) ?: -1f
            if (prevBiCost >= 0f) return null
            if (p2.isNotEmpty() && triModel != null) {
                val tk = "$p2|$prev"
                if (triModel.known(tk) && triModel.cost(tk, lower) < 0f) {
                    for (w in triModel.next(tk)) {
                        if (w == lower || w.length != lower.length) continue
                        val c = triModel.cost(tk, w)
                        if (c < 0f || c > 1.3f) break
                        if (editCost(lang, lower, w, 0.85f, touches) <= 0.85f) return w
                    }
                }
            }
            if (model != null && model.known(prev)) {
                for (w in model.next(prev)) {
                    if (w == lower || w.length != lower.length) continue
                    val c = model.cost(prev, w)
                    if (c < 0f || c > 0.9f) break
                    if (editCost(lang, lower, w, 0.75f, touches) <= 0.75f) return w
                }
            }
            return null
        }
        // Даже при точном касании допускаем редкую замену одной соседней
        // буквы, когда обе ручные таблицы согласны и исходная пара неизвестна.
        if (p2.isNotEmpty() && lowerRank >= 10_000 && contextBonus(lang, prev, lower) == 0f) {
            val rows = contextRows(lang, prev)
            rows.curatedTri?.singleOrNull { w ->
                w.length == lower.length && w in rows.curatedBi.orEmpty() &&
                    d.rankOf(w) in 0..500 && lower.indices.count { lower[it] != w[it] } == 1 &&
                    lower.indices.all { lower[it] == w[it] || adjacent(lang, lower[it], w[it]) }
            }?.let { return it }
        }
        if (p2.isNotEmpty() && triModel != null) {
            val tk = "$p2|$prev"
            if (triModel.known(tk) && triModel.cost(tk, lower) < 0f) {
                for (w in triModel.next(tk)) {
                    if (w == lower || kotlin.math.abs(w.length - lower.length) > 1) continue
                    val c = triModel.cost(tk, w)
                    if (c < 0f || c > Typo.realWordMaxCost + 0.4f) break
                    if (editCost(lang, lower, w, Typo.realWordMaxEdit, touches) <= Typo.realWordMaxEdit) return w
                }
            }
        }
        if (model == null) return null
        if (!model.known(prev) || model.cost(prev, lower) >= 0f) return null
        for (w in model.next(prev)) {
            if (w == lower || kotlin.math.abs(w.length - lower.length) > 1) continue
            val c = model.cost(prev, w)
            if (c < 0f || c > Typo.realWordMaxCost) break // дальше варианты только менее вероятные
            if (editCost(lang, lower, w, Typo.realWordMaxEdit, touches) <= Typo.realWordMaxEdit) return w
        }
        return null
    }

    private val QWERTY_TO_RU: Map<Char, Char> = "qwertyuiopasdfghjklzxcvbnm".zip("йцукенгшщзфывапролдячсмить").toMap()
    private val RU_TO_QWERTY: Map<Char, Char> = buildMap {
        for ((k, v) in QWERTY_TO_RU) put(v, k)
    }

    /** «ghbdtn» — забыли переключить раскладку: то же самое на русской или английской, если такое слово частое. */
    private fun otherLayoutWord(lower: String, lang: KeyboardLanguage): String? {
        if (lower.length < 3) return null
        val (table, code) = when (lang.baseId) {
            "en" -> QWERTY_TO_RU to "ru"
            "ru" -> RU_TO_QWERTY to "en"
            else -> return null
        }
        val sb = StringBuilder(lower.length)
        for (c in lower) sb.append(table[c] ?: return null)
        val w = sb.toString()
        return w.takeIf { (dicts[code]?.rank?.get(it) ?: Int.MAX_VALUE) < 20_000 }
    }

    /**
     * Сводит своё исправление с ответом системной проверки (Gboard, Samsung): слово есть в её словаре — не трогаем,
     * рекомендацию используем, когда нет своего варианта. Учитываем личные слова и недавние отмены.
     */
    internal fun mergeSystem(word: String, decision: Correction?, sys: SystemSpell.Result?, lang: KeyboardLanguage, strength: String): String? {
        val own = decision?.text
        if (sys == null || !sys.hasOpinion || !lang.autoCorrect) return own
        val clean = word.trim()
        if (clean.length < 2 || clean.last() in "-'’ʼ") return own
        val lower = clean.lowercase()
        // слово другой письменности (английское на русской раскладке) системная проверка этого языка не поймёт
        if (!lang.keyPositions.containsKey(lower[0])) return own
        if (isRejected(uKey(lang, lower)) || learned(lang, lower) || isPersonal(lang, lower)) return own
        if (protectedSpelling(clean, lower, lang) || typoFix(lang, lower) != null) return own
        if (clean.first().isUpperCase() || (own == null && lower.length <= 3)) return own
        if ((systemMisses[lang.id]?.size ?: 0) >= 3) return own
        if ((systemFalsePositives[lang.id]?.size ?: 0) >= 3) return own
        if (!sys.typo) {
            if (own != null && decision.confident) {
                if (isKnown(lower, lang)) return own
                systemMisses.getOrPut(lang.id) { ConcurrentHashMap.newKeySet() } += lower
                return own
            }
            return null
        }
        val wordKnown = isKnown(lower, lang)
        if (wordKnown) {
            if (own == null && (dictFor(lang)?.rankOf(lower) ?: Int.MAX_VALUE) < 20_000) {
                systemFalsePositives.getOrPut(lang.id) { ConcurrentHashMap.newKeySet() } += lower
            }
            return own
        }
        // Не подменяем локальный выбор, сделанный с учётом касаний и контекста,
        // другим словом только из-за того, что проверка успела ответить.
        if (own != null) return own
        val first = sys.suggestions.firstOrNull { sameScript(lang, it) } ?: return null
        if (lang.baseId == "ru" && lower.replace('ё', 'е') == first.lowercase().replace('ё', 'е')) return null
        if (sys.recommended) return first
        // короткие слова без уверенной рекомендации не трогаем
        if (strength != "NORMAL" || lower.length < 3) return null
        // без рекомендации первый вариант берём, только если это действительно близкая опечатка
        val limit = when {
            lower.length <= 4 -> 4.5f
            lower.length <= 7 -> 7f
            else -> 9.5f
        }
        return if (editCost(lang, lower, first.lowercase(), limit, null) <= limit) first else null
    }

    // ---------------------------------------------------------------- подсказки

    /** Продолжения по префиксу: сначала ваши частые слова, затем самые частые в языке (с учётом диакритики). */
    private fun completions(lower: String, lang: KeyboardLanguage, limit: Int, prev: String = ""): List<String> {
        val scored = HashMap<String, Float>()
        val useDiacriticFolding = lang.accents.isNotEmpty()
        val bucket = if (lower.isNotEmpty()) userWordsByPrefix["${lang.id}:${foldChar(lower[0])}"] else userWordsByLang[lang.id]
        if (!bucket.isNullOrEmpty()) {
            val dCheck = dictFor(lang)
            var checked = 0
            for ((w, n) in bucket) {
                if (checked++ and 255 == 0) checkCancelled()
                if (useDiacriticFolding) {
                    if (!matchesTypedPrefix(w, lower)) continue
                } else {
                    if (w.length <= lower.length || !w.startsWith(lower)) continue
                }
                val matches = if (useDiacriticFolding) {
                    w != lower && (w.length > lower.length || foldWord(w) == foldWord(lower))
                } else {
                    w.length > lower.length
                }
                if (matches) {
                    // случайно набранное один раз (часто — опечатка) в подсказки не лезет
                    if (n < LEARNED && dCheck?.rank?.containsKey(w) != true) continue
                    scored[w] = min(scored[w] ?: Float.MAX_VALUE, 3f - kotlin.math.ln(1f + n))
                }
            }
        }
        val d = dictFor(lang)
        if (d != null) {
            val pool = max(limit * 2, Typo.completionPool)
            for (r in d.completionRanks(lower, pool)) {
                val w = d.words[r]
                val s = kotlin.math.ln(2f + r) - 0.7f * kotlin.math.ln(1f + userCount(lang, w))
                scored[w] = min(scored[w] ?: Float.MAX_VALUE, s)
            }
            // Подсказки с диакритикой при наборе без неё (румынский: sa→să, stii→știi, sti→știu/știi и др.)
            if (useDiacriticFolding) {
                for (r in d.completionRanks(lower, pool, folded = true)) {
                    val w = d.words[r]
                    val boost = if (w.length == lower.length) 0.55f else 0.15f
                    val s = kotlin.math.ln(2f + r) - 0.7f * kotlin.math.ln(1f + userCount(lang, w)) - boost
                    scored[w] = min(scored[w] ?: Float.MAX_VALUE, s)
                }
            }
            // продолжения, обычные после предыдущего слова или пары слов, — даже если само слово не из самых частых
            if (prev.isNotEmpty()) {
                val rows = contextRows(lang, prev)
                val after = buildList {
                    addAll(rows.curatedTri.orEmpty())
                    addAll(rows.tri?.words.orEmpty())
                    addAll(rows.curatedBi.orEmpty())
                    addAll(rows.bi?.words.orEmpty())
                }
                for (w in after) {
                    val ok = if (useDiacriticFolding) w != lower && matchesTypedPrefix(w, lower) else w.length > lower.length && w.startsWith(lower)
                    if (ok) {
                        scored.putIfAbsent(w, kotlin.math.ln(2f + (d.rankOf(w).takeIf { it >= 0 } ?: 100_000)))
                    }
                }
            }
            // Дефисные слова для слитного префикса («изз» → «из-за», «вообщет» → «вообще-то», «коеч» → «кое-что»)
            if (lang.baseId == "ru" && lower.length >= 3 && '-' !in lower) {
                for (r in d.hyphenCompletionRanks(lower, 4)) {
                    val w = d.words[r]
                    val s = kotlin.math.ln(2f + r) - 0.7f * kotlin.math.ln(1f + userCount(lang, w))
                    scored[w] = min(scored[w] ?: Float.MAX_VALUE, s)
                }
            }
            // частых продолжений не хватило — редкие формы: «респонд…» → «респондентов»
            if (scored.size < limit && lower.length >= 3) {
                val maxRareRank = if (lower.length <= 4) 60_000 else 120_000
                d.rare?.completions(lower, limit, maxRareRank)?.forEach { (w, r) ->
                    val s = kotlin.math.ln(2f + r) - 0.7f * kotlin.math.ln(1f + userCount(lang, w))
                    scored[w] = min(scored[w] ?: Float.MAX_VALUE, s)
                }
            }
        }
        if (prev.isNotEmpty()) for (e in scored.entries) e.setValue(e.value - Typo.ctxCompletion * contextBonus(lang, prev, e.key))
        // Если набран ASCII-префикс и есть вариант с диакритикой той же формы (știi vs stii), убираем дубликат без диакритики
        val diacriticFolded = if (useDiacriticFolding && foldWord(lower) == lower) {
            scored.keys.mapNotNull { w -> val f = foldWord(w); if (f != w) f else null }.toHashSet()
        } else emptySet()
        return scored.entries
            .asSequence()
            .filter { (w, _) -> diacriticFolded.isEmpty() || w !in diacriticFolded }
            .sortedBy { it.value }
            .take(limit)
            .map { properCase(lang, it.key) }
            .toList()
    }

    internal fun predict(
        word: String,
        previous: String,
        undo: UndoAutoCorrectState?,
        lang: KeyboardLanguage,
        capitalizeNext: Boolean,
        strength: String = "SAFE",
        autoCorrect: Boolean = true,
        touches: List<KeyTouch?>? = null,
        sys: SystemSpell.Result? = null,
        wholeWord: Boolean = false,
        previous2: String = "",
        contextBefore: String = "",
        cachedCorrection: Correction? = null,
        cancelled: (() -> Boolean)? = null
    ): PredictionSnapshot? {
        if (cancelled?.invoke() == true) return null
        cancelCheck.set(cancelled)
        return try {
            prev2Local.set(lookupForm(previous2.trim(), lang))
            val neuralCtx = contextBefore.ifBlank { listOf(previous2, previous).filter { it.isNotBlank() }.joinToString(" ") }
            neuralContextLocal.set(neuralCtx)
            // После пробела nextWords запрашивает predictNext самостоятельно.
            if (word.isNotBlank() && neuralCtx.isNotBlank()) {
                neuralScorerLocal.set(NeuralLM.contextScorer(neuralCtx, lang))
                checkCancelled()
            }
            useNeuralInContextLocal.set(true)
            predictInner(word, previous, undo, lang, capitalizeNext, strength, autoCorrect, touches, sys, wholeWord, cachedCorrection)
        } catch (_: Cancelled) {
            null
        } finally {
            cancelCheck.set(null)
            contextRowsLocal.remove()
            prev2Local.set("")
            neuralContextLocal.set(null)
            neuralScorerLocal.set(null)
            useNeuralInContextLocal.set(false)
        }
    }

    /** Опечатка из глубокого хвоста словаря субтитров («компьтер» → «компьютер», «изините» → «извините») — только для подсказки. */
    private fun rareTailSuggestion(
        lower: String,
        lang: KeyboardLanguage,
        prev: String,
        touches: List<KeyTouch?>?
    ): String? {
        if (lower.length < 6 || lower.any { !it.isLetter() }) return null
        if (userCount(lang, lower) > 0 || isPersonal(lang, lower)) return null
        val d = dictFor(lang) ?: return null
        if (d.rank.containsKey(lower)) return null
        val r = d.rare?.rankOf(lower) ?: -1
        if (r < 85_000) return null
        if (contextBonus(lang, prev, lower) > 0f) return null
        val cands = nearWords(lower, lang, Typo.subSound + 0.1f, 2, prev, touches)
        val tb = cands.firstOrNull() ?: return null
        if (tb.rank >= 5_000 || tb.word in d.names || tb.word.startsWith(lower)) return null
        if (cands.size >= 2 && cands[1].score - tb.score < 2.0f) return null
        if (lang.baseId == "ru" && tb.word.endsWith("ться") && lower.endsWith("тся")) return null
        return tb.word
    }

    /** Поднимать ли лучшее продолжение в центр вместо набранного слова, если оно заметно вероятнее (как в GBoard). */
    private fun shouldPromoteCompletion(
        lower: String,
        bestComp: String,
        lang: KeyboardLanguage,
        prev: String
    ): Boolean {
        if (userCount(lang, lower) >= LEARNED || isPersonal(lang, lower)) return false
        val d = dictFor(lang) ?: return false
        val cleanMain = d.rank[lower]
        val compLower = bestComp.lowercase()
        val compMain = d.rank[compLower]
        if (cleanMain == null && compMain != null) return true
        val cleanRank = cleanMain ?: d.rankOf(lower).takeIf { it >= 0 } ?: return false
        val compRank = compMain ?: d.rankOf(compLower).takeIf { it >= 0 } ?: return false
        val cleanScore = freqCost(cleanRank) - userBonus(lang, lower) - contextBonus(lang, prev, lower)
        val compScore = freqCost(compRank) - userBonus(lang, compLower) - contextBonus(lang, prev, compLower)
        return cleanScore - compScore >= 1.5f
    }

    private fun predictInner(
        word: String,
        previous: String,
        undo: UndoAutoCorrectState?,
        lang: KeyboardLanguage,
        capitalizeNext: Boolean,
        strength: String,
        autoCorrect: Boolean,
        touches: List<KeyTouch?>?,
        sys: SystemSpell.Result?,
        wholeWord: Boolean,
        cachedCorrection: Correction?
    ): PredictionSnapshot {
        val clean = word.trim()
        if (clean.isEmpty()) return nextWords(previous, undo, lang, capitalizeNext)

        val prevLower = previous.trim().lowercase()
        if (prevLower.isNotEmpty()) contextRows(lang, prevLower)
        val lower = clean.lowercase()
        val allCaps = clean.length > 1 && clean.all { it.isUpperCase() }
        val cap = clean.first().isUpperCase()
        val sysOk = sys != null && sys.inDictionary && !sys.typo
        val known = isKnown(lower, lang) || sysOk
        val cleanTouches = touches?.takeIf { it.size == clean.length }
        val own = cachedCorrection ?: autoCorrection(clean, lang, strength, previous, touches)
        val mergedFix = mergeSystem(clean, own, sys, lang, strength)
        val autoFix = if (autoCorrect) mergedFix else null
        val suggestedFix = mergedFix ?: if (known && !allCaps && !isRejected(uKey(lang, lower))) {
            rareTailSuggestion(lower, lang, prevLower, cleanTouches)
                ?.let { applyCase(properCase(lang, it), cap, allCaps) }
        } else null
        val sysTrusted = sys != null && (systemFalsePositives[lang.id]?.size ?: 0) < 3
        // варианты системной проверки — только для неизвестного слова, когда системный спеллчекер не ошибается на частых словах
        val sysAlt = if (!known && sysTrusted && sys.typo) {
            sys.suggestions.filter { sameScript(lang, it) }.map { applyCase(it, cap, allCaps) }.filter { it != clean && it != suggestedFix }
        } else emptyList()
        // слово уже набрано целиком (курсор поставили на него): дописывать нечего, нужны исправления
        val exact = if (wholeWord && !known) emptyList() else completions(lower, lang, 3, prevLower)
        // дописывание с опечаткой в набранной части встаёт впереди точного, только если оно заметно вероятнее
        // (у готового слова из словаря «похожие» только мешают: «или» → «ели»)
        val fuzzy = if (wholeWord || known) emptyList()
        else fuzzyCompletions(lower, lang, prevLower, cleanTouches, 3)
        val merged = if (fuzzy.isEmpty()) exact else {
            val d = dictFor(lang)
            fun unified(w: String): Float {
                val l = w.lowercase()
                return freqCost(d?.rankOf(l)?.takeIf { it >= 0 } ?: 200_000) - userBonus(lang, l) - contextBonus(lang, prevLower, l)
            }
            val out = ArrayList<String>(3)
            var e = 0
            var f = 0
            while (out.size < 3 && (e < exact.size || f < fuzzy.size)) {
                val takeFuzzy = f < fuzzy.size && (e >= exact.size || fuzzy[f].score + Typo.fuzzyMargin < unified(exact[e]))
                val w = if (takeFuzzy) properCase(lang, fuzzy[f++].word) else exact[e++]
                if (out.none { it.equals(w, true) }) out += w
            }
            out
        }
        val comps = merged.map { applyCase(it, cap, allCaps) }.filter { it != clean && it != suggestedFix }

        val chips = when {
            suggestedFix != null -> listOf(
                SuggestionChipModel(if (autoFix != null) "«$clean»" else clean, clean, isKeepExact = true, isExplicitKeep = true),
                SuggestionChipModel(suggestedFix, suggestedFix, isPrimary = true, isAutoCommit = autoFix != null),
                (sysAlt.firstOrNull() ?: comps.firstOrNull() ?: alternativeTo(suggestedFix, lower, lang, previous, touches, cap, allCaps))
                    ?.takeIf { !it.equals(clean, true) && !it.equals(suggestedFix, true) }
                    ?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY
            )
            sysAlt.isNotEmpty() -> listOf(
                SuggestionChipModel(clean, clean, isKeepExact = true, isExplicitKeep = true),
                SuggestionChipModel(sysAlt[0], sysAlt[0], isPrimary = true),
                (sysAlt.getOrNull(1) ?: comps.firstOrNull())?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY
            )
            known -> {
                if (!wholeWord && comps.isNotEmpty() && shouldPromoteCompletion(lower, comps[0], lang, prevLower)) {
                    listOf(
                        SuggestionChipModel(clean, clean, isKeepExact = true),
                        SuggestionChipModel(comps[0], comps[0], isPrimary = true),
                        comps.getOrNull(1)?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY
                    )
                } else {
                    listOf(
                        comps.getOrNull(0)?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY,
                        SuggestionChipModel(clean, clean, isPrimary = true, isKeepExact = true),
                        comps.getOrNull(1)?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY
                    )
                }
            }
            comps.isNotEmpty() -> listOf(
                SuggestionChipModel(if (autoCorrect) "«$clean»" else clean, clean, isKeepExact = true),
                SuggestionChipModel(comps[0], comps[0], isPrimary = true),
                comps.getOrNull(1)?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY
            )
            else -> {
                // похожие слова — только как подсказки, без замены по пробелу
                val maxNear = if (clean.length >= 6) 10.5f else 9f
                val nearList = if (clean.length >= 3) {
                    nearWords(lower, lang, maxNear, 2, previous, cleanTouches, multiTouch = cleanTouches != null)
                        .map { applyCase(properCase(lang, it.word), cap, allCaps) }
                        .toMutableList()
                } else mutableListOf()
                if (nearList.isEmpty() && clean.length >= 5) {
                    splitWords(lower, lang, normal = true, prev = prevLower)?.first?.let {
                        nearList += applyCase(it, cap, allCaps)
                    }
                }
                if (nearList.isNotEmpty()) {
                    listOf(
                        SuggestionChipModel(clean, clean, isKeepExact = true, isExplicitKeep = true),
                        SuggestionChipModel(nearList[0], nearList[0], isPrimary = true),
                        nearList.getOrNull(1)?.let { SuggestionChipModel(it, it) } ?: SuggestionChipModel.EMPTY
                    )
                } else {
                    listOf(
                        SuggestionChipModel.EMPTY,
                        SuggestionChipModel(clean, clean, isPrimary = true, isKeepExact = true),
                        SuggestionChipModel.EMPTY
                    )
                }
            }
        }
        // забыли переключить раскладку — вариант на другом языке вместо последней подсказки
        val switched = if (!known && suggestedFix == null) otherLayoutWord(lower, lang)?.let { applyCase(it, cap, allCaps) } else null
        val finalChips = if (switched != null) chips.dropLast(1) + SuggestionChipModel(switched, switched) else chips
        return PredictionSnapshot(finalChips, autoFix, clean, if (autoCorrect) own?.text else null, sys != null, known)
    }

    /** Второй по вероятности вариант исправления — для правой подсказки. */
    private fun alternativeTo(
        fix: String,
        lower: String,
        lang: KeyboardLanguage,
        previous: String,
        touches: List<KeyTouch?>?,
        cap: Boolean,
        allCaps: Boolean
    ): String? {
        if (lower.length < 3) return null
        val t = touches?.takeIf { it.size == lower.length }
        return nearWords(lower, lang, 9f, 3, previous.trim().lowercase(), t)
            .map { applyCase(it.word, cap, allCaps) }
            .firstOrNull { !it.equals(fix, ignoreCase = true) }
    }

    private fun nextWords(
        previous: String,
        undo: UndoAutoCorrectState?,
        lang: KeyboardLanguage,
        cap: Boolean
    ): PredictionSnapshot {
        val prev = previous.trim().lowercase()
        val set = LinkedHashSet<String>()
        val d = dictFor(lang)
        if (prev.isNotEmpty()) {
            val prefix = "${lang.id}:$prev|"
            val p2 = prev2Local.get().orEmpty()
            val scored = LinkedHashMap<String, Float>()
            fun addScore(raw: String, pts: Float) {
                val w = raw.lowercase()
                if (w.isBlank() || w == prev) return
                scored[w] = (scored[w] ?: 0f) + pts
            }
            // личные тройки пользователя: O(1) выборка из индекса без сканирования всей карты
            if (p2.isNotEmpty()) {
                userTrigramsByPrev["${lang.id}:$p2|$prev"]?.entries
                    ?.sortedByDescending { it.value }
                    ?.take(6)
                    ?.forEach { e ->
                        val pts = if (e.value >= 2) 15f + 2.5f * kotlin.math.ln(1f + e.value) else 5.5f
                        addScore(e.key, pts)
                    }
            }
            // личные связки пользователя: O(1) выборка по предыдущему слову
            userBigramsByPrev["${lang.id}:$prev"]?.entries
                ?.sortedByDescending { it.value }
                ?.take(8)
                ?.forEach { e ->
                    val pts = if (e.value >= 2) 12f + 2.2f * kotlin.math.ln(1f + e.value) else 1.8f
                    addScore(e.key, pts)
                }
            // разговорные тройки слов
            val curatedTri = if (p2.isNotEmpty()) when (lang.baseId) {
                "ru" -> ruTrigrams["$p2|$prev"].orEmpty()
                "en" -> enTrigrams["$p2|$prev"].orEmpty()
                else -> emptyList()
            } else emptyList()
            curatedTri.forEachIndexed { idx, w ->
                addScore(w, (9.5f - idx * 1.1f).coerceAtLeast(5.0f))
            }
            // тройки из корпусной модели (учитываем реальную вероятность -ln P)
            val triModel = d?.trigrams
            if (p2.isNotEmpty() && triModel != null) {
                val triKey = "$p2|$prev"
                triModel.next(triKey).take(8).forEachIndexed { idx, w ->
                    val c = triModel.cost(triKey, w).takeIf { it >= 0f } ?: (2.5f + idx * 0.5f)
                    addScore(w, (Typo.ctxCap - c).coerceAtLeast(0.6f) * 2.1f + (1.6f - idx * 0.15f).coerceAtLeast(0f))
                }
            }
            // разговорные пары слов: для английского компенсируют веб-корпус, для русского мягко дополняют модель
            val curatedBi = when (lang.baseId) {
                "ru" -> ruBigrams[prev].orEmpty()
                "en" -> enBigrams[prev].orEmpty()
                else -> emptyList()
            }
            val biModel = d?.bigrams
            val hasBigModel = biModel != null && lang.baseId == "ru"
            curatedBi.forEachIndexed { idx, w ->
                val base = when {
                    lang.baseId == "en" -> 6.4f
                    hasBigModel -> if (idx == 0) 2.2f else 0.9f
                    else -> if (idx == 0) 5.8f else 3.2f
                }
                addScore(w, (base - idx * 0.45f).coerceAtLeast(0.4f))
            }
            // пары из корпусной модели (учитываем -ln P)
            biModel?.next(prev)?.take(10)?.forEachIndexed { idx, w ->
                val c = biModel.cost(prev, w).takeIf { it >= 0f } ?: (3.0f + idx * 0.4f)
                addScore(w, (Typo.ctxCap - c).coerceAtLeast(0.3f) * 1.15f + (0.7f - idx * 0.06f).coerceAtLeast(0f))
            }
            // нейросеть ruBERT-tiny2 (русский + английский): понимает контекст всего предложения и падежи.
            // У новых пользователей (пока нет своих биграмм) даём ей больший вес, чтобы подсказки сразу были умными.
            val neuralCtx = neuralContextLocal.get().orEmpty().ifBlank { listOf(p2, prev).filter { it.isNotBlank() }.joinToString(" ") }
            if (neuralCtx.isNotBlank() && NeuralLM.isReady() && NeuralLM.supports(lang)) {
                val neuralScale = if (userBigrams.size < 30) 1.55f else 1.20f
                NeuralLM.predictNext(neuralCtx, lang, limit = 6).forEachIndexed { idx, (w, pts) ->
                    addScore(w, pts * neuralScale + (1.4f - idx * 0.16f).coerceAtLeast(0f))
                }
            }
            scored.entries.sortedByDescending { it.value }.take(3).forEach { (w, _) ->
                set.add(properCase(lang, w))
            }
        }
        // остальное — самые частые слова языка, чтобы строка подсказок не стояла пустой («…»)
        if (set.size < 3) {
            val starters = if (prev.isEmpty()) (SENTENCE_STARTERS[lang.id] ?: lang.dict?.let { SENTENCE_STARTERS[it] }).orEmpty() else emptyList()
            for (w in starters) if (set.size < 3) set.add(w)
            val top = d?.words
            if (top != null) {
                // свои слова пользователя — не «самые частые слова языка» (если словарь не целиком из них)
                val skipMine = d.mine.size * 2 < top.size
                var i = 0
                while (set.size < 3 && i < min(top.size, 60)) {
                    val w = top[i++]
                    if (w != prev && w.isNotBlank() && w.all { it.isLetter() } && !(skipMine && d.mine.containsKey(w))) set.add(w)
                }
            }
        }
        val words = set.filter { it.isNotBlank() }.map { if (lang.baseId == "en" && it == "i") "I" else applyCase(it, cap, false) }
        val a = words.getOrElse(0) { "" }
        val b = words.getOrElse(1) { "" }
        val c = words.getOrElse(2) { "" }
        val left = if (undo != null) {
            SuggestionChipModel("↶ ${undo.originalWord}", undo.originalWord, isUndo = true)
        } else SuggestionChipModel(b, b)
        val right = if (undo != null) SuggestionChipModel(b, b) else SuggestionChipModel(c, c)
        return PredictionSnapshot(listOf(left, SuggestionChipModel(a, a, isPrimary = true), right), null, "")
    }
}
