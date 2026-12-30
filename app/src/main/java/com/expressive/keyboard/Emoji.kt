package com.expressive.keyboard

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Paint as AndroidPaint
import android.util.LruCache
import java.io.File
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap

// ============================================================================
// ЭМОДЗИ: КАТАЛОГ UNICODE 18, ПОИСК, ТОНА КОЖИ И ВСТРОЕННЫЕ СТИЛИ
// Каталог и листы стилей собираются скриптом tools/emoji/build_emoji.py.
// ============================================================================

@Immutable
class EmojiItem(
    val emoji: String,
    /** Номер в листах стилей; у вариантов тона номера идут сразу после основного. */
    val index: Int,
    val variants: List<String>,
    val nameEn: String,
    val nameRu: String,
    /** Имена и ключевые слова в нижнем регистре, слова через пробел — для поиска. */
    val haystack: String,
    /** Системный шрифт умеет рисовать этот эмодзи (новые эмодзи на старом Android — нет). */
    val system: Boolean
) {
    // Имена в нижнем регистре считаются один раз при загрузке каталога: поиск идёт на каждую введённую букву,
    // и раньше lowercase() вызывался для каждого из ~3800 эмодзи на каждый запрос.
    val nameEnLower: String = nameEn.lowercase()
    val nameRuLower: String = nameRu.lowercase()
}

@Immutable
data class EmojiCategory(val id: String, val icon: String, val items: List<EmojiItem>) {
    val title: String get() = tr(TITLES[id] ?: id)

    companion object {
        val TITLES = mapOf(
            "smileys" to "Смайлы и эмоции", "people" to "Люди", "nature" to "Животные и природа",
            "food" to "Еда и напитки", "travel" to "Путешествия и места", "activities" to "Занятия",
            "objects" to "Предметы", "symbols" to "Символы", "flags" to "Флаги"
        )
        val ICONS = mapOf(
            "smileys" to "😀", "people" to "👋", "nature" to "🐻", "food" to "🍔", "travel" to "✈️",
            "activities" to "⚽", "objects" to "💡", "symbols" to "💕", "flags" to "🏳️"
        )
    }
}

object EmojiCatalog {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + BackgroundErrors)
    var categories by mutableStateOf<List<EmojiCategory>>(emptyList())
        private set
    @Volatile private var started = false
    /** Эмодзи и его варианты (с FE0F и без) → номер в листах. */
    @Volatile private var indices: Map<String, Int> = emptyMap()
    @Volatile private var items: Map<String, EmojiItem> = emptyMap()
    /** Плоский список основных эмодзи: поиск не обходит категории и списки вариантов. */
    @Volatile private var allItems: List<EmojiItem> = emptyList()
    /** Слово → лучший эмодзи для подсказки в строке подсказок (как на iPhone). */
    @Volatile private var wordIndex: Map<String, String> = emptyMap()

    /** Панель эмодзи открыта — грузить сейчас же, без отсрочки. */
    @Volatile private var urgent = false

    /**
     * Каталог (≈3800 эмодзи с проверкой, какие умеет рисовать система) собирается в фоне. При запуске клавиатуры —
     * с отсрочкой, чтобы не мешать первым нажатиям; если панель эмодзи открыли раньше — сразу.
     */
    fun warmUp(context: Context, now: Boolean = false) {
        if (now) urgent = true
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch {
            var waited = 0
            while (!urgent && waited < 4000) {
                delay(100)
                waited += 100
            }
            val list = runCatching { load(app) }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) { categories = list }
        }
    }

    private fun load(context: Context): List<EmojiCategory> {
        val paint = AndroidPaint()
        val out = ArrayList<EmojiCategory>()
        val idx = HashMap<String, Int>(8192)
        val byEmoji = HashMap<String, EmojiItem>(4096)
        val flat = ArrayList<EmojiItem>(4096)
        var group: String? = null
        var groupItems = ArrayList<EmojiItem>()
        var n = 0
        fun flush() {
            val g = group ?: return
            out += EmojiCategory(g, EmojiCategory.ICONS[g] ?: "😀", groupItems)
        }
        context.assets.open("emoji/emoji.txt").bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.isEmpty()) continue
                // заголовок — «#symbols»; строка эмодзи #️⃣ тоже начинается с «#», но после неё табуляция.
                // Раньше она открывала лишнюю вкладку «😀» перед флагами, и иконки вкладок в настройках съезжали на одну
                if (line[0] == '#' && line.length > 1 && line.indexOf('\t') < 0 && line[1].isLetter()) {
                    flush()
                    group = line.substring(1)
                    groupItems = ArrayList()
                    continue
                }
                val p = line.split('\t')
                if (p.size < 5) continue
                val emoji = p[0]
                val variants = if (p[1].isEmpty()) emptyList() else p[1].split(' ')
                val hay = " " + (p[2] + " " + p[3] + " " + p[4]).lowercase().replace(" | ", " ") + " "
                val ok = runCatching { paint.hasGlyph(emoji) }.getOrDefault(true)
                // Optional field: number of original sprite slots for tones, or -1
                // if the base was also added after the sprite sheets were built.
                val spriteVariants = p.getOrNull(5)?.toIntOrNull() ?: variants.size
                val item = EmojiItem(emoji, if (spriteVariants >= 0) n else -1, variants, p[2], p[3], hay, ok)
                groupItems += item
                flat += item
                byEmoji[emoji] = item
                if (spriteVariants >= 0) {
                    idx[emoji] = n
                    idx.putIfAbsent(emoji.replace("️", ""), n)
                    n++
                }
                for ((i, v) in variants.withIndex()) {
                    byEmoji[v] = item
                    if (i >= spriteVariants) continue
                    idx[v] = n
                    idx.putIfAbsent(v.replace("️", ""), n)
                    n++
                }
            }
        }
        flush()
        indices = idx
        items = byEmoji
        allItems = flat
        wordIndex = buildWordIndex(flat)
        return out
    }

    private val STOP_WORDS = setOf(
        "face", "person", "people", "sign", "button", "symbol", "mark", "with", "and", "the", "for", "from", "into",
        "over", "under", "hand", "hands", "man", "woman", "boy", "girl", "open", "closed", "light", "dark", "medium",
        "skin", "tone", "flag", "small", "large", "big", "little", "white", "black", "red", "blue", "green", "yellow",
        "orange", "purple", "brown", "right", "left", "down", "back", "next", "very", "just", "that", "this", "what",
        "лицо", "человек", "люди", "знак", "кнопка", "символ", "для", "без", "под", "над", "или", "при", "про", "это",
        "как", "что", "где", "кто", "все", "всё", "еще", "ещё", "очень", "просто", "рука", "руки", "глаз", "глаза",
        "рот", "белый", "черный", "чёрный", "красный", "синий", "зеленый", "зелёный", "желтый", "жёлтый", "флаг"
    )

    /** Самые частые слова (EN + RU) → эталонный эмодзи; работают мгновенно, ещё до полной загрузки каталога. */
    private val CURATED_EMOJI_WORDS: Map<String, String> = mapOf(
        // эмоции и реакции (EN)
        "love" to "❤️", "heart" to "❤️", "hearts" to "💕", "brokenheart" to "💔",
        "fire" to "🔥", "lit" to "🔥", "hot" to "🥵", "cold" to "🥶", "freeze" to "🥶",
        "laugh" to "😂", "laughing" to "😂", "haha" to "😂", "hahaha" to "😂", "lol" to "😂", "lmao" to "🤣", "rofl" to "🤣",
        "smile" to "😊", "happy" to "😊", "glad" to "😊", "joy" to "😊", "blush" to "😊",
        "sad" to "😢", "cry" to "😭", "crying" to "😭", "tears" to "😭", "sob" to "😭",
        "angry" to "😠", "mad" to "😡", "rage" to "🤬", "annoyed" to "😒",
        "cool" to "😎", "awesome" to "🤩", "amazing" to "🤩", "wow" to "😮", "omg" to "😱", "shock" to "😱", "scared" to "😨",
        "kiss" to "😘", "hug" to "🤗", "hugs" to "🤗", "wink" to "😉", "angel" to "😇", "devil" to "😈",
        "sleep" to "😴", "sleepy" to "😴", "tired" to "🥱", "yawn" to "🥱", "goodnight" to "🌙", "night" to "🌙",
        "think" to "🤔", "thinking" to "🤔", "hmm" to "🤔", "shrug" to "🤷", "facepalm" to "🤦",
        "sick" to "🤒", "ill" to "🤒", "vomit" to "🤮", "nerd" to "🤓", "clown" to "🤡", "ghost" to "👻", "skull" to "💀", "dead" to "💀",
        "mindblown" to "🤯", "melt" to "🫠", "melting" to "🫠", "salute" to "🫡", "party" to "🥳", "celebrate" to "🎉",
        "ok" to "👌", "okay" to "👌", "yes" to "👍", "yeah" to "👍", "yep" to "👍", "no" to "👎", "nope" to "👎",
        "thanks" to "🙏", "thank" to "🙏", "please" to "🙏", "pray" to "🙏", "sorry" to "🙏",
        "hi" to "👋", "hello" to "👋", "hey" to "👋", "bye" to "👋", "goodbye" to "👋", "wave" to "👋",
        "clap" to "👏", "bravo" to "👏", "strong" to "💪", "gym" to "💪", "muscle" to "💪", "eyes" to "👀", "look" to "👀",
        "100" to "💯", "hundred" to "💯", "poop" to "💩", "check" to "✅", "done" to "✅", "warning" to "⚠️",
        // еда, природа, вещи (EN)
        "birthday" to "🎂", "cake" to "🍰", "gift" to "🎁", "present" to "🎁", "balloon" to "🎈",
        "pizza" to "🍕", "burger" to "🍔", "fries" to "🍟", "sushi" to "🍣", "taco" to "🌮", "pasta" to "🍝",
        "coffee" to "☕", "tea" to "🍵", "beer" to "🍺", "wine" to "🍷", "cocktail" to "🍸", "water" to "💧",
        "apple" to "🍎", "banana" to "🍌", "strawberry" to "🍓", "cherry" to "🍒", "peach" to "🍑", "watermelon" to "🍉",
        "chocolate" to "🍫", "cookie" to "🍪", "donut" to "🍩", "icecream" to "🍦", "candy" to "🍬", "food" to "🍽️",
        "cat" to "🐱", "kitty" to "🐱", "kitten" to "🐱", "dog" to "🐶", "puppy" to "🐶",
        "bear" to "🐻", "panda" to "🐼", "fox" to "🦊", "lion" to "🦁", "tiger" to "🐯", "monkey" to "🐵",
        "frog" to "🐸", "duck" to "🦆", "chicken" to "🐔", "penguin" to "🐧", "bird" to "🐦", "butterfly" to "🦋",
        "fish" to "🐟", "whale" to "🐳", "shark" to "🦈", "unicorn" to "🦄", "dragon" to "🐉", "bee" to "🐝", "snake" to "🐍",
        "sun" to "☀️", "sunny" to "☀️", "moon" to "🌙", "star" to "⭐", "stars" to "✨", "sparkle" to "✨",
        "rain" to "🌧️", "snow" to "❄️", "cloud" to "☁️", "rainbow" to "🌈", "lightning" to "⚡", "thunder" to "⚡",
        "flower" to "🌸", "flowers" to "💐", "rose" to "🌹", "tree" to "🌳", "earth" to "🌍", "world" to "🌍",
        "music" to "🎵", "song" to "🎶", "guitar" to "🎸", "piano" to "🎹", "headphones" to "🎧", "mic" to "🎤",
        "car" to "🚗", "bus" to "🚌", "train" to "🚆", "plane" to "✈️", "flight" to "✈️", "rocket" to "🚀", "bike" to "🚲",
        "home" to "🏠", "house" to "🏠", "work" to "💼", "office" to "🏢", "school" to "🏫", "hospital" to "🏥",
        "money" to "💸", "cash" to "💵", "dollar" to "💵", "rich" to "🤑", "diamond" to "💎", "crown" to "👑", "king" to "👑", "queen" to "👑",
        "phone" to "📱", "call" to "📞", "laptop" to "💻", "computer" to "💻", "camera" to "📷", "photo" to "📸",
        "movie" to "🎬", "film" to "🎬", "game" to "🎮", "gaming" to "🎮", "book" to "📖", "books" to "📚",
        "time" to "⏰", "clock" to "🕒", "alarm" to "⏰", "calendar" to "📅", "idea" to "💡", "lock" to "🔒", "key" to "🔑",
        "football" to "⚽", "soccer" to "⚽", "basketball" to "🏀", "tennis" to "🎾", "trophy" to "🏆", "medal" to "🏅",
        // эмоции и частые слова (RU)
        "люблю" to "❤️", "любовь" to "❤️", "сердце" to "❤️", "сердечко" to "❤️", "сердечки" to "💕",
        "огонь" to "🔥", "пожар" to "🔥", "жарко" to "🥵", "холодно" to "🥶", "мороз" to "🥶",
        "хаха" to "😂", "хахах" to "😂", "хахаха" to "😂", "смех" to "😂", "смешно" to "😂", "ржу" to "🤣", "лол" to "😂", "угар" to "🤣",
        "улыбка" to "😊", "радость" to "😊", "рад" to "😊", "рада" to "😊", "счастье" to "😊", "счастлив" to "😊",
        "грустно" to "😢", "грусть" to "😢", "печаль" to "😢", "плачу" to "😭", "слезы" to "😭", "слёзы" to "😭",
        "злость" to "😠", "злой" to "😠", "злюсь" to "😡", "бесит" to "🤬",
        "круто" to "😎", "класс" to "😎", "супер" to "🤩", "вау" to "😮", "ого" to "😮", "шок" to "😱", "страшно" to "😨",
        "целую" to "😘", "поцелуй" to "😘", "чмок" to "😘", "обнимаю" to "🤗", "обнимашки" to "🤗", "подмигиваю" to "😉",
        "ангел" to "😇", "черт" to "😈", "чёрт" to "😈", "спать" to "😴", "сплю" to "😴", "сон" to "😴", "устал" to "🥱", "устала" to "🥱",
        "думаю" to "🤔", "хм" to "🤔", "хз" to "🤷", "болею" to "🤒", "клоун" to "🤡", "призрак" to "👻", "череп" to "💀",
        "праздник" to "🎉", "ура" to "🎉", "поздравляю" to "🥳", "др" to "🎂", "торт" to "🍰", "подарок" to "🎁",
        "ок" to "👌", "окей" to "👌", "да" to "👍", "нет" to "👎", "спасибо" to "🙏", "пожалуйста" to "🙏", "извини" to "🙏", "прости" to "🙏",
        "привет" to "👋", "приветик" to "👋", "здравствуйте" to "👋", "пока" to "👋", "браво" to "👏", "сила" to "💪", "спорт" to "💪",
        "пицца" to "🍕", "бургер" to "🍔", "суши" to "🍣", "кофе" to "☕", "чай" to "🍵", "пиво" to "🍺", "вино" to "🍷", "вода" to "💧",
        "яблоко" to "🍎", "банан" to "🍌", "клубника" to "🍓", "арбуз" to "🍉", "шоколад" to "🍫", "мороженое" to "🍦", "еда" to "🍽️",
        "кот" to "🐱", "котик" to "🐱", "кошка" to "🐱", "собака" to "🐶", "пес" to "🐶", "пёс" to "🐶", "щенок" to "🐶",
        "медведь" to "🐻", "мишка" to "🐻", "панда" to "🐼", "лиса" to "🦊", "лягушка" to "🐸", "птица" to "🐦", "бабочка" to "🦋", "рыба" to "🐟",
        "солнце" to "☀️", "луна" to "🌙", "звезда" to "⭐", "звезды" to "✨", "дождь" to "🌧️", "снег" to "❄️", "радуга" to "🌈", "молния" to "⚡",
        "цветок" to "🌸", "цветы" to "💐", "роза" to "🌹", "дерево" to "🌳", "мир" to "🌍", "земля" to "🌍",
        "музыка" to "🎵", "песня" to "🎶", "машина" to "🚗", "авто" to "🚗", "самолет" to "✈️", "самолёт" to "✈️", "ракета" to "🚀",
        "дом" to "🏠", "домой" to "🏠", "работа" to "💼", "деньги" to "💸", "алмаз" to "💎", "корона" to "👑", "король" to "👑",
        "телефон" to "📱", "комп" to "💻", "ноут" to "💻", "фото" to "📸", "кино" to "🎬", "фильм" to "🎬", "игра" to "🎮", "книга" to "📖",
        "время" to "⏰", "часы" to "🕒", "идея" to "💡", "замок" to "🔒", "ключ" to "🔑", "футбол" to "⚽", "кубок" to "🏆", "готово" to "✅"
    )

    private fun buildWordIndex(flat: List<EmojiItem>): Map<String, String> {
        val map = HashMap<String, String>(4096)
        // сначала точные однословные названия (высший приоритет)
        for (it in flat) {
            if (!it.system) continue
            for (name in listOf(it.nameEnLower, it.nameRuLower)) {
                val w = name.trim().replace('ё', 'е')
                if (w.length >= 3 && ' ' !in w && w !in STOP_WORDS) map.putIfAbsent(w, it.emoji)
            }
        }
        // затем отдельные ключевые слова
        for (it in flat) {
            if (!it.system) continue
            for (tok in it.haystack.split(' ')) {
                val w = tok.replace('ё', 'е')
                if (w.length >= 3 && w !in STOP_WORDS && w.all { c -> c.isLetter() }) {
                    map.putIfAbsent(w, it.emoji)
                }
            }
        }
        return map
    }

    /** Подходящий эмодзи для набранного слова (как на клавиатуре Apple). */
    fun suggestForWord(rawWord: String): String? {
        val w = rawWord.trim().lowercase().replace('ё', 'е')
        if (w.length < 2) return null
        CURATED_EMOJI_WORDS[w]?.let { return it }
        if (w.length < 3) return null
        return wordIndex[w]
    }

    fun indexOf(emoji: String): Int = indices[emoji] ?: indices[emoji.replace("️", "")] ?: -1

    /** Основной эмодзи (для варианта тона — его основа). */
    fun item(emoji: String): EmojiItem? = items[emoji]

    /**
     * Последние запросы: панель поиска пересчитывается на каждую введённую букву, а полный перебор каталога
     * с сортировкой — самая дорогая часть. Кэш маленький, поэтому память не растёт.
     */
    private val cache = object : LinkedHashMap<String, List<EmojiItem>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<EmojiItem>>?): Boolean = size > 24
    }

    /** Разбиение запроса по пробелам без Regex: он компилировался на каждый вызов поиска. */
    private fun words(query: String): List<String> {
        val out = ArrayList<String>(4)
        val sb = StringBuilder()
        for (ch in query) {
            if (ch.isWhitespace()) {
                if (sb.isNotEmpty()) { out += sb.toString(); sb.clear() }
            } else sb.append(ch)
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }

    /** Поиск по названиям и ключевым словам на английском и русском: «кот», «heart», «смех». */
    fun search(query: String, limit: Int = 120): List<EmojiItem> {
        val tokens = words(query.trim().lowercase())
        val list = allItems
        if (tokens.isEmpty() || list.isEmpty()) return emptyList()
        val key = "$limit|${tokens.joinToString(" ")}"
        synchronized(cache) { cache[key] }?.let { return it }
        val scored = ArrayList<Pair<Int, EmojiItem>>()
        for (it in list) {
            var score = 0
            for (t in tokens) {
                val s = when {
                    it.nameRuLower == t || it.nameEnLower == t -> 0
                    it.haystack.contains(" $t ") -> 1
                    it.haystack.contains(" $t") -> 2
                    it.haystack.contains(t) -> 4
                    else -> -1
                }
                if (s < 0) { score = -1; break }
                score += s
            }
            if (score >= 0) scored += score to it
        }
        val result = scored.sortedWith(compareBy({ it.first }, { it.second.index })).take(limit).map { it.second }
        synchronized(cache) { cache[key] = result }
        return result
    }
}

/** Встроенные стили эмодзи — картинки в листах 16×16, чтобы не скачивать шрифты. */
object EmojiStyles {
    const val SYSTEM = "SYSTEM"
    const val IOS = "ios"
    const val CUSTOM = "CUSTOM"
    private const val CELL = 64
    private const val GRID = 16
    private const val IOS_CDN = "https://cdn.jsdelivr.net/npm/emoji-datasource-apple/img/apple/64/"

    /** id → (название, лицензия). */
    val builtIn: List<Triple<String, String, String>> = listOf(
        Triple("twemoji", "Twemoji (Discord, X)", "CC-BY 4.0"),
        Triple("noto", "Noto (Google, Android)", "Apache 2.0"),
        Triple("blob", "Blob (Android 7)", "Apache 2.0"),
        Triple("openmoji", "OpenMoji", "CC BY-SA 4.0")
    )

    fun isImageStyle(style: String) = builtIn.any { it.first == style }

    private val have = ConcurrentHashMap<String, BitSet>()
    private val sheets = LruCache<String, ImageBitmap>(4)
    private val iosCache = LruCache<String, ImageBitmap>(256)
    private val iosMissing = ConcurrentHashMap<String, Boolean>()
    private val iosDispatcher = Dispatchers.IO.limitedParallelism(4)

    private fun index(context: Context, style: String): BitSet = have.getOrPut(style) {
        val bits = BitSet()
        runCatching {
            val s = context.assets.open("emoji/$style/index.txt").bufferedReader().use { it.readText() }
            for (i in s.indices) if (s[i] == '1') bits.set(i)
        }
        bits
    }

    fun has(context: Context, style: String, index: Int): Boolean = index >= 0 && index(context, style).get(index)

    fun cached(style: String, sheet: Int): ImageBitmap? = sheets.get("$style/$sheet")

    suspend fun sheet(context: Context, style: String, sheet: Int): ImageBitmap? {
        val key = "$style/$sheet"
        sheets.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            sheets.get(key) ?: runCatching {
                context.assets.open("emoji/$key.webp").use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()?.also { sheets.put(key, it) }
        }
    }

    private fun emojiCodepoints(emoji: String): String {
        val codes = ArrayList<String>(4)
        var i = 0
        while (i < emoji.length) {
            val cp = emoji.codePointAt(i)
            codes.add(Integer.toHexString(cp))
            i += Character.charCount(cp)
        }
        return codes.joinToString("-")
    }

    fun cachedIos(emoji: String): ImageBitmap? = iosCache.get(emoji)

    suspend fun iosBitmap(context: Context, emoji: String): ImageBitmap? {
        iosCache.get(emoji)?.let { return it }
        if (iosMissing.containsKey(emoji)) return null
        return withContext(iosDispatcher) {
            iosCache.get(emoji)?.let { return@withContext it }
            val full = emojiCodepoints(emoji)
            val dir = File(context.filesDir, "emoji-ios").apply { mkdirs() }
            val file = File(dir, "$full.png")
            if (file.isFile && file.length() > 0L) {
                val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
                if (bmp != null) {
                    iosCache.put(emoji, bmp)
                    return@withContext bmp
                }
            }
            val candidates = buildList {
                add(full)
                val stripped = full.split('-').filter { it != "fe0f" }.joinToString("-")
                if (stripped.isNotEmpty() && stripped != full) add(stripped)
            }
            for (code in candidates) {
                val bytes = runCatching {
                    val conn = (java.net.URL("$IOS_CDN$code.png").openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 5_000
                        readTimeout = 8_000
                        setRequestProperty("User-Agent", "ExpressiveKeyboard")
                    }
                    try {
                        if (conn.responseCode == 200) conn.inputStream.use { it.readBytes() } else null
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull() ?: continue
                val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
                if (bmp != null) {
                    runCatching { file.writeBytes(bytes) }
                    iosCache.put(emoji, bmp)
                    return@withContext bmp
                }
            }
            iosMissing[emoji] = true
            null
        }
    }

    fun srcOffset(index: Int): IntOffset {
        val i = index % (GRID * GRID)
        return IntOffset((i % GRID) * CELL, (i / GRID) * CELL)
    }

    val srcSize = IntSize(CELL, CELL)
}

/** Стиль эмодзи из настроек: встроенный набор картинок, iOS, свой шрифт или системный шрифт. */
@Composable
fun EmojiGlyph(emoji: String, size: Dp, style: String, font: FontFamily?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    if (style == EmojiStyles.IOS) {
        val iosBmp by produceState(EmojiStyles.cachedIos(emoji), emoji, style) {
            if (value == null) value = EmojiStyles.iosBitmap(context, emoji)
        }
        val bmp = iosBmp
        if (bmp != null) {
            Canvas(modifier.size(size)) {
                drawImage(
                    bmp,
                    dstSize = IntSize(this.size.width.toInt().coerceAtLeast(1), this.size.height.toInt().coerceAtLeast(1)),
                    filterQuality = FilterQuality.Medium
                )
            }
            return
        }
    }
    val index = remember(emoji, EmojiCatalog.categories) { EmojiCatalog.indexOf(emoji) }
    val image = EmojiStyles.isImageStyle(style) && EmojiStyles.has(context, style, index)
    if (image) {
        val sheetNo = index / 256
        val sheet by produceState(EmojiStyles.cached(style, sheetNo), style, sheetNo) {
            if (value == null) value = EmojiStyles.sheet(context, style, sheetNo)
        }
        val s = sheet
        if (s != null) {
            val src = EmojiStyles.srcOffset(index)
            Canvas(modifier.size(size)) {
                drawImage(
                    s, srcOffset = src, srcSize = EmojiStyles.srcSize,
                    dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()), filterQuality = FilterQuality.Medium
                )
            }
            return
        }
    }
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Text(emoji, fontSize = (size.value * 0.78f).sp, fontFamily = if (style == EmojiStyles.CUSTOM) font else null, maxLines = 1)
    }
}
