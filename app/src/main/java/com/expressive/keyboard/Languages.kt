package com.expressive.keyboard

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

// ============================================================================
// 13. ЯЗЫКИ: РАСКЛАДКИ, ВАРИАНТЫ ПРИ УДЕРЖАНИИ, СЛОВАРИ, НАБОР КОРЕЙСКОГО И ВЬЕТНАМСКОГО
// Язык — это ряды букв (shift и ⌫ добавляются в последний ряд сами), что даёт Shift
// для письменностей без регистра, варианты при удержании и код словаря подсказок.
// ============================================================================

/** Как из набранных клавиш получается слово: просто буквы, слоги хангыля, Telex или фонетический бенгальский. */
enum class Composer { NONE, HANGUL, TELEX, PINYIN, KANA, ETHIOPIC, BANGLA_PHONETIC }

@Immutable
class KeyboardLanguage(
    val id: String,
    /** Короткий код на клавише смены языка: "RU". */
    val label: String,
    /** Название на пробеле — на самом языке. */
    val spaceLabel: String,
    /** Название для настроек (по-русски). */
    val title: String,
    /** Язык для голосового ввода и перевода. */
    val locale: String,
    val rows: List<List<String>>,
    /** Что вводит клавиша с Shift, если у письменности нет заглавных (хинди, тайский, грузинский, корейский). */
    val shiftMap: Map<String, String> = emptyMap(),
    /** Буквы с диакритикой при удержании: ключ — буква на клавише. */
    val accents: Map<String, List<String>> = emptyMap(),
    /** Код словаря FrequencyWords; null — словаря нет, подсказки только из выученных слов. */
    val dict: String? = null,
    val hasCase: Boolean = true,
    val composer: Composer = Composer.NONE,
    /** Пробелы между словами не ставятся (тайский) — автоисправление по пробелу бессмысленно. */
    val autoCorrect: Boolean = true,
    val rtl: Boolean = false,
    val fromPlugin: String? = null,
    /** Ряды заменены своей раскладкой из настроек. */
    val customLayout: Boolean = false
) {
    /** Тот же язык (словарь, голос, перевод) с другими рядами букв. */
    fun withRows(newRows: List<List<String>>): KeyboardLanguage = KeyboardLanguage(
        id, label, spaceLabel, title, locale, newRows, shiftMap, accents, dict, hasCase, composer, autoCorrect, rtl, fromPlugin, true
    )

    /** Язык правил и словаря: все английские варианты ведут себя как "en". */
    val baseId: String get() = if (dict == "en") "en" else id

    override fun equals(other: Any?): Boolean = other is KeyboardLanguage && other.id == id && other.fromPlugin == fromPlugin
    override fun hashCode(): Int = id.hashCode()
    override fun toString(): String = id

    /** Название для настроек на языке интерфейса: по-русски из описания, иначе — из системы (EN/ES). */
    fun displayTitle(): String {
        if (id == "hinglish") return if (I18n.isEnglish) "Hinglish (Hindi + English)" else title
        if (!I18n.isEnglish) return title
        val uiLocale = if (I18n.lang == "es") java.util.Locale.forLanguageTag("es") else java.util.Locale.ENGLISH
        val name = runCatching { java.util.Locale.forLanguageTag(locale).getDisplayName(uiLocale) }.getOrNull()
        return when (composer) {
            Composer.PINYIN -> "Chinese ${if (id == "zh-tw") "Traditional " else ""}(Pinyin)"
            Composer.KANA -> "Japanese (Romaji → Kana)"
            Composer.TELEX -> "Vietnamese (Telex)"
            Composer.ETHIOPIC -> if (id == "ti") "Tigrinya" else "Amharic"
            Composer.BANGLA_PHONETIC -> "Bangla (Phonetic)"
            else -> name?.takeIf { it.isNotBlank() && it != locale }?.replaceFirstChar { it.titlecase(uiLocale) } ?: title
        }
    }

    /** Все буквы раскладки — для свайп-набора и поиска соседних клавиш. */
    val letters: Set<String> by lazy { rows.flatten().toSet() }

    /** Позиции клавиш (ряд, столбец со сдвигом ряда) — соседние клавиши дешевле при исправлении опечаток. */
    val keyPositions: Map<Char, Pair<Float, Float>> by lazy {
        val m = HashMap<Char, Pair<Float, Float>>()
        val widest = rows.maxOfOrNull { it.size } ?: 10
        rows.forEachIndexed { r, row ->
            val shift = (widest - row.size) / 2f
            row.forEachIndexed { c, k -> if (k.length == 1) m[k[0]] = r.toFloat() to (c + shift) }
        }
        m
    }

    companion object {
        val RU: KeyboardLanguage get() = Languages.RU
        val EN: KeyboardLanguage get() = Languages.EN
    }
}

object Languages {
    /** "qwerty" → по символу; "ض ص لا" (с пробелами) → по словам. */
    private fun r(s: String): List<String> =
        if (' ' in s) s.split(' ').filter { it.isNotEmpty() }
        else buildList { var i = 0; while (i < s.length) { val cp = s.codePointAt(i); add(String(Character.toChars(cp))); i += Character.charCount(cp) } }

    /** "aàá eé" → a: [à, á], e: [é]. */
    private fun acc(s: String): Map<String, List<String>> =
        s.split(' ').filter { it.isNotEmpty() }.associate { t -> val p = r(t); p.first() to p.drop(1) }

    /** "aA bB" → a→A, b→B (Shift для письменностей без регистра). */
    private fun sh(s: String): Map<String, String> =
        s.split(' ').filter { it.isNotEmpty() }.associate { t -> val p = r(t); p[0] to p.drop(1).joinToString("") }

    private fun L(
        id: String, label: String, space: String, title: String, locale: String, rows: List<String>,
        accents: String = "", shift: String = "", dict: String? = id, hasCase: Boolean = true,
        composer: Composer = Composer.NONE, autoCorrect: Boolean = true, rtl: Boolean = false
    ) = KeyboardLanguage(
        id, label, space, title, locale, rows.map(::r), sh(shift), acc(accents),
        dict ?: id.takeIf { composer == Composer.NONE && it in TypingPacks.available }, hasCase, composer, autoCorrect, rtl
    )

    private val QWERTY = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val BENGALI_ROWS = listOf(
        "অ আ ই ঈ উ ঊ এ ঐ ও ঔ",
        "ক খ গ ঘ ঙ চ ছ জ ঝ ঞ",
        "ট ঠ ড ঢ ণ ত থ দ ধ ন",
        "প ফ ব ভ ম য র ল শ ষ",
        "স হ ড় ঢ় য় ৎ ং ঃ ঁ ্"
    )
    // Стандартная мобильная раскладка Gboard для арабского (все 28 букв + ذ + ء ؤ ى ة)
    private val ARABIC_ROWS = listOf(
        "ض ص ث ق ف غ ع ه خ ح ج",
        "ش س ي ب ل ا ت ن م ك ط",
        "ذ ء ؤ ر ى ة و ز ظ د"
    )
    private const val ARABIC_ACCENTS = "اأإآٱ يئى ىئي ءئؤ هةّ تة وؤ ضَ صً ثُ قٌ فِ غٍ عْ خـ"
    private val SPANISH_ROWS = listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm")
    private const val SPANISH_ACCENTS = "aá eé ií oó uúü nñ"

    /** Амхарский и тигринья: на латинской клавише мелко — её слог (удержанием вставляется сразу). */
    private const val ETHIOPIC_ACCENTS = "hህሕ lል mም rር sስሽጽ xሽ qቅ bብ vቭ tትጥ cችጭ nንኝ kክ wው zዝዥ yይ dድ jጅ gግ fፍ pፕጵ aአ uኡ iኢ eእኤ oኦ"

    /** InScript (хинди): у других индийских письменностей те же клавиши — блоки Unicode идут параллельно. */
    private val INSCRIPT_ROWS = listOf("ौ ै ा ी ू ब ह ग द ज ड", "ो े ् ि ु प र क त च ट", "ं म न व ल स य")
    private const val INSCRIPT_SHIFT = "ौऔ ैऐ ाआ ीई ूऊ बभ हङ गघ दध जझ डढ ोओ ेए ्अ िइ ुउ पफ रऱ कख तथ चछ टठ ंँ मण नञ वऋ लळ सश यष"

    /** Раскладка InScript в другой письменности: сдвиг кода символа; несуществующих там букв просто нет. */
    private fun indic(id: String, label: String, space: String, title: String, locale: String, offset: Int, dict: String?): KeyboardLanguage {
        fun conv(t: String): String? {
            val r = t.map { c -> if (c in '\u0900'..'\u097F') c + offset else c }.joinToString("")
            return r.takeIf { it.all { ch -> Character.getType(ch) != Character.UNASSIGNED.toInt() } }
        }
        fun convAll(s: String) = s.split(' ').filter { it.isNotEmpty() }.mapNotNull(::conv).joinToString(" ")
        return L(id, label, space, title, locale, INSCRIPT_ROWS.map(::convAll), shift = convAll(INSCRIPT_SHIFT), dict = dict, hasCase = false)
    }
    private val QWERTZ = listOf("qwertzuiop", "asdfghjkl", "yxcvbnm")
    private const val RU_ROWS_1 = "йцукенгшщзх"
    private const val RU_ROWS_2 = "фывапролджэ"
    private const val RU_ROWS_3 = "ячсмитьбю"

    val RU = L("ru", "RU", "Русский", "Русский", "ru-RU", listOf(RU_ROWS_1, RU_ROWS_2, RU_ROWS_3), dict = "ru")
    val EN = L("en", "EN", "English", "Английский", "en-US", QWERTY, dict = "en")

    val builtIn: List<KeyboardLanguage> = listOf(
        RU, EN,
        // варианты английского: та же раскладка и словарь, свой язык голосового ввода и перевода
        L("en-gb", "GBR", "English (UK)", "Английский (Великобритания)", "en-GB", QWERTY, dict = "en"),
        L("en-au", "AUS", "English (AU)", "Английский (Австралия)", "en-AU", QWERTY, dict = "en"),
        L("en-ca", "CAN", "English (CA)", "Английский (Канада)", "en-CA", QWERTY, dict = "en"),
        L("en-in", "IND", "English (IN)", "Английский (Индия)", "en-IN", QWERTY, dict = "en"),
        L("hinglish", "HI-EN", "Hinglish", "Хинглиш (Hindi + English)", "hi-Latn", QWERTY, dict = "hinglish"),
        L("en-ie", "IRL", "English (IE)", "Английский (Ирландия)", "en-IE", QWERTY, dict = "en"),
        L("en-nz", "NZL", "English (NZ)", "Английский (Новая Зеландия)", "en-NZ", QWERTY, dict = "en"),
        L("en-za", "ZAF", "English (ZA)", "Английский (ЮАР)", "en-ZA", QWERTY, dict = "en"),
        L("uk", "UK", "Українська", "Украинский", "uk-UA", listOf("йцукенгшщзхї", "фівапролджє", "ячсмитьбю"), "гґ ь'ʼ"),
        L("be", "BE", "Беларуская", "Белорусский", "be-BY", listOf("йцукенгшўзх'", "фывапролджэ", "ячсмітьбю"), "её гґ", dict = null),
        L("kk", "KK", "Қазақ", "Казахский", "kk-KZ", listOf("әіңғүұқөһ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = "kk"),
        L("ky", "KY", "Кыргызча", "Киргизский", "ky-KG", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), "нң оө уү", dict = null),
        L("tg", "TG", "Тоҷикӣ", "Таджикский", "tg-TJ", listOf("ғӣқӯҳҷ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("tt", "TT", "Татарча", "Татарский", "tt-RU", listOf("әөүҗңһ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("ba", "BA", "Башҡортса", "Башкирский", "ba-RU", listOf("әөүғҡңҙҫһ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("mn", "MN", "Монгол", "Монгольский", "mn-MN", listOf("фцужэнгшүзкъ", "йыбөахролдп", "ячёсмитьвю"), "её", dict = null),
        L("bg", "BG", "Български", "Болгарский", "bg-BG", listOf("явертъуиопшщ", "асдфгхйклчю", "зьцжбнм"), "иѝ", dict = "bg"),
        L("sr", "SR", "Српски", "Сербский", "sr-RS", listOf("љњертзуиопшђ", "асдфгхјклчћ", "џцвбнмж"), dict = "sr"),
        L("mk", "MK", "Македонски", "Македонский", "mk-MK", listOf("љњертѕуиопшѓ", "асдфгхјклчќ", "зџцвбнмж"), "иѝ еѐ", dict = "mk"),
        L("de", "DE", "Deutsch", "Немецкий", "de-DE", listOf("qwertzuiopü", "asdfghjklöä", "yxcvbnm"), "sß eéè aàâ oô", dict = "de"),
        L("fr", "FR", "Français", "Французский", "fr-FR", listOf("azertyuiop", "qsdfghjklm", "wxcvbn'"), "aàâæä eéèêë iîï oôœö uùûü cç yÿ", dict = "fr"),
        L("es", "ES", "Español", "Испанский", "es-ES", SPANISH_ROWS, SPANISH_ACCENTS, dict = "es"),
        L("es-mx", "MX", "Español (México)", "Испанский (Мексика)", "es-MX", SPANISH_ROWS, SPANISH_ACCENTS, dict = "es"),
        L("es-419", "LAT", "Español (Latinoamérica)", "Испанский (Латинская Америка)", "es-419", SPANISH_ROWS, SPANISH_ACCENTS, dict = "es"),
        L("it", "IT", "Italiano", "Итальянский", "it-IT", QWERTY, "aà eèé iì oò uù", dict = "it"),
        L("pt", "PT", "Português", "Португальский", "pt-BR", listOf("qwertyuiop", "asdfghjklç", "zxcvbnm"), "aãáàâ eéê ií oõóô uúü", dict = "pt"),
        L("nl", "NL", "Nederlands", "Нидерландский", "nl-NL", QWERTY, "eéëè iïí oóö uúü aá", dict = "nl"),
        L("pl", "PL", "Polski", "Польский", "pl-PL", QWERTY, "aą cć eę lł nń oó sś zżź", dict = "pl"),
        L("cs", "CS", "Čeština", "Чешский", "cs-CZ", listOf("qwertzuiopú", "asdfghjklů", "yxcvbnm"), "aá cč dď eéě ií nň oó rř sš tť uúů yý zž", dict = "cs"),
        L("sk", "SK", "Slovenčina", "Словацкий", "sk-SK", listOf("qwertzuiopú", "asdfghjklô", "yxcvbnmä"), "aáä cč dď eé ií lĺľ nň oóô rŕ sš tť uú yý zž", dict = "sk"),
        L("sl", "SL", "Slovenščina", "Словенский", "sl-SI", listOf("qwertzuiopš", "asdfghjklčž", "yxcvbnm"), "cčć sš zž", dict = "sl"),
        L("hr", "HR", "Hrvatski", "Хорватский", "hr-HR", listOf("qwertzuiopšđ", "asdfghjklčćž", "yxcvbnm"), dict = "hr"),
        L("bs", "BS", "Bosanski", "Боснийский", "bs-BA", listOf("qwertzuiopšđ", "asdfghjklčćž", "yxcvbnm"), dict = "bs"),
        L("sq", "SQ", "Shqip", "Албанский", "sq-AL", listOf("qwertzuiopç", "asdfghjklë", "yxcvbnm"), dict = "sq"),
        L("hu", "HU", "Magyar", "Венгерский", "hu-HU", listOf("qwertzuiopőú", "asdfghjkléáű", "yxcvbnmöüó"), "aá eé ií oóöő uúüű", dict = "hu"),
        L("ro", "RO", "Română", "Румынский", "ro-RO", QWERTY, "aăâ iî sș tț", dict = "ro"),
        L("tr", "TR", "Türkçe", "Турецкий", "tr-TR", listOf("qwertyuıopğü", "asdfghjklşi", "zxcvbnmöç"), "aâ cç gğ iîı oöô sş uüû", shift = "iİ ıI", dict = "tr"),
        L("az", "AZ", "Azərbaycan", "Азербайджанский", "az-AZ", listOf("qüertyuiopöğ", "asdfghjklıə", "zxcvbnmçş"), "üw uü iİ ıI", shift = "iİ ıI", dict = null),
        L("uz", "UZ", "Oʻzbek", "Узбекский", "uz-UZ", listOf("qwertyuiopʻ", "asdfghjkl", "zxcvbnm"), "oʻ gʻ", dict = null),
        L("sv", "SV", "Svenska", "Шведский", "sv-SE", listOf("qwertyuiopå", "asdfghjklöä", "zxcvbnm"), "eé aá", dict = "sv"),
        L("fi", "FI", "Suomi", "Финский", "fi-FI", listOf("qwertyuiopå", "asdfghjklöä", "zxcvbnm"), "sš zž", dict = "fi"),
        L("no", "NO", "Norsk", "Норвежский", "nb-NO", listOf("qwertyuiopå", "asdfghjkløæ", "zxcvbnm"), "eéè oóòô aàá", dict = "no"),
        L("da", "DA", "Dansk", "Датский", "da-DK", listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnm"), "eé aá oó", dict = "da"),
        L("is", "IS", "Íslenska", "Исландский", "is-IS", listOf("qwertyuiopð", "asdfghjklæ", "zxcvbnmþ"), "aá eé ií oóö uú yý", dict = "is"),
        L("et", "ET", "Eesti", "Эстонский", "et-EE", listOf("qwertyuiopüõ", "asdfghjklöä", "zxcvbnm"), "sš zž", dict = "et"),
        L("lv", "LV", "Latviešu", "Латышский", "lv-LV", QWERTY, "aā cč eē gģ iī kķ lļ nņ sš uū zž", dict = "lv"),
        L("lt", "LT", "Lietuvių", "Литовский", "lt-LT", listOf("ąčęėįšųūž", "qwertyuiop", "asdfghjkl", "zxcvbnm"), dict = "lt"),
        L("ca", "CA", "Català", "Каталанский", "ca-ES", listOf("qwertyuiop", "asdfghjklç", "zxcvbnm"), "aà eéè ií oóò uúü l·", dict = "ca"),
        L("eu", "EU", "Euskara", "Баскский", "eu-ES", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), dict = "eu"),
        L("gl", "GL", "Galego", "Галисийский", "gl-ES", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), "aá eé ií oó uúü", dict = "gl"),
        L("eo", "EO", "Esperanto", "Эсперанто", "eo", QWERTY, "cĉ gĝ hĥ jĵ sŝ uŭ", dict = "eo"),
        L("mt", "MT", "Malti", "Мальтийский", "mt-MT", listOf("qwertyuiopġħ", "asdfghjklċ", "zxcvbnmż"), "aà eè iì oò uù", dict = null),
        L("ga", "GA", "Gaeilge", "Ирландский", "ga-IE", QWERTY, "aá eé ií oó uú", dict = null),
        L("cy", "CY", "Cymraeg", "Валлийский", "cy-GB", QWERTY, "aâ eê iî oô uû wŵ yŷ", dict = null),
        L("af", "AF", "Afrikaans", "Африкаанс", "af-ZA", QWERTY, "eéèêë iîï oôö uûü yý", dict = "af"),
        L("id", "ID", "Indonesia", "Индонезийский", "id-ID", QWERTY, dict = "id"),
        L("ms", "MS", "Melayu", "Малайский", "ms-MY", QWERTY, dict = "ms"),
        L("tl", "TL", "Filipino", "Филиппинский", "fil-PH", QWERTY, "nñ", dict = "tl"),
        L("sw", "SW", "Kiswahili", "Суахили", "sw-KE", QWERTY, dict = null),
        L("vi", "VI", "Tiếng Việt", "Вьетнамский (Telex)", "vi-VN", QWERTY, "aăâ dđ eê oôơ uư", dict = "vi", composer = Composer.TELEX, autoCorrect = false),
        L(
            "el", "EL", "Ελληνικά", "Греческий", "el-GR", listOf("ςερτυθιοπ", "ασδφγηξκλ", "ζχψωβνμ"),
            "αά εέ ηή ιίϊΐ οό υύϋΰ ωώ σς", dict = "el"
        ),
        L(
            "ka", "KA", "ქართული", "Грузинский", "ka-GE", listOf("ქწერტყუიოპ", "ასდფგჰჯკლ", "ზხცვბნმ"),
            shift = "წჭ რღ ტთ სშ ჯჟ ზძ ცჩ", dict = "ka", hasCase = false
        ),
        L(
            "hy", "HY", "Հայերեն", "Армянский", "hy-AM", listOf("էթփձջրչճժծ", "քոեռտըւիօպ", "ասդֆգհյկլխ", "զղցվբնմշ"),
            "եև", dict = "hy"
        ),
        L("he", "HE", "עברית", "Иврит", "he-IL", listOf("קראטוןםפ", "שדגכעיחלךף", "זסבהנמצתץ"), dict = "he", hasCase = false, rtl = true),
        L(
            "ar", "AR", "العربية", "Арабский", "ar-SA",
            ARABIC_ROWS,
            ARABIC_ACCENTS, dict = "ar", hasCase = false, rtl = true
        ),
        L(
            "ar-eg", "EG", "العربية (مصر)", "Арабский (Египет)", "ar-EG",
            ARABIC_ROWS,
            ARABIC_ACCENTS, dict = "ar", hasCase = false, rtl = true
        ),
        L(
            "fa", "FA", "فارسی", "Персидский", "fa-IR",
            listOf("ض ص ث ق ف غ ع ه خ ح ج چ", "ش س ی ب ل ا ت ن م ک گ", "ظ ط ز ر ذ د پ و ژ"),
            "اآأإ یئ هۀة وؤ", dict = "fa", hasCase = false, rtl = true
        ),
        L(
            "ur", "UR", "اردو", "Урду", "ur-PK",
            listOf("ط ص ھ د ٹ پ ت ب ج ح", "م و ر ن ل ہ ا ک ی", "ق ف ے س ش غ ع"),
            "دڈذ رڑزژ نں سث تث ضظ حخ جچ کگ اآ یئ ہۃ", dict = "ur", hasCase = false, rtl = true
        ),
        L(
            "ur-in", "UR", "اردو (بھارت)", "Урду (Индия)", "ur-IN",
            listOf("ط ص ھ د ٹ پ ت ب ج ح", "م و ر ن ل ہ ا ک ی", "ق ف ے س ش غ ع"),
            "دڈذ رڑزژ نں سث تث ضظ حخ جچ کگ اآ یئ ہۃ", dict = "ur", hasCase = false, rtl = true
        ),
        L(
            "hi", "HI", "हिन्दी", "Хинди", "hi-IN",
            listOf("ौ ै ा ी ू ब ह ग द ज ड", "ो े ् ि ु प र क त च ट", "ं म न व ल स य"),
            accents = "रृऋ",
            shift = "ौऔ ैऐ ाआ ीई ूऊ बभ हङ गघ दध जझ डढ ोओ ेए ्अ िइ ुउ पफ रऱ कख तथ चछ टठ ंँ मण नञ वऋ लळ सश यष",
            dict = "hi", hasCase = false
        ),
        L(
            "mr", "MR", "मराठी", "Маратхи", "mr-IN",
            listOf("ौ ै ा ी ू ब ह ग द ज ड", "ो े ् ि ु प र क त च ट", "ं म न व ल स य"),
            accents = "रृऋ लळ",
            shift = "ौऔ ैऐ ाआ ीई ूऊ बभ हङ गघ दध जझ डढ ोओ ेए ्अ िइ ुउ पफ रऱ कख तथ चछ टठ ंँ मण नञ वऋ लळ सश यष",
            dict = null, hasCase = false
        ),
        L(
            "ne", "NE", "नेपाली", "Непальский", "ne-NP",
            listOf("ौ ै ा ी ू ब ह ग द ज ड", "ो े ् ि ु प र क त च ट", "ं म न व ल स य"),
            shift = "ौऔ ैऐ ाआ ीई ूऊ बभ हङ गघ दध जझ डढ ोओ ेए ्अ िइ ुउ पफ रऱ कख तथ चछ टठ ंँ मण नञ वऋ लळ सश यष",
            dict = null, hasCase = false
        ),
        L(
            "th", "TH", "ไทย", "Тайский", "th-TH",
            listOf("ๅภถุึคตจขช", "ๆไำพะัีรนยบลฃ", "ฟหกดเ้่าสวง", "ผปแอิืทมใฝ"),
            shift = "ๅ+ ภ๑ ถ๒ ุ๓ ึ๔ คู ต฿ จ๕ ข๖ ช๗ ไ\" ำฎ พฑ ะธ ัํ ี๊ รณ นฯ ยญ บฐ ฃฅ ฟฤ หฆ กฏ ดโ เฌ ้็ ่๋ าษ สศ วซ ผ( ป) แฉ อฮ ิฺ ื์ มฒ ใฬ ฝฦ",
            dict = "th", hasCase = false, autoCorrect = false
        ),
        // бирманский (мьянманский): как Myanmar в Windows и Gboard — буквы в логическом порядке Unicode
        L(
            "my", "MY", "မြန်မာ", "Бирманский (мьянманский)", "my-MM",
            listOf("ဆ တ န မ အ ပ က င သ စ ဟ", "ေ ျ ိ ် ါ ့ ြ ု ူ း ဒ", "ဖ ထ ခ လ ဘ ည ာ ယ ရ"),
            accents = "း၊။ ဧ၏ ယ၎",
            shift = "ဆဈ တဝ နဣ မ၎ အဤ ပ၌ ကဥ င၍ သဿ စဏ ဟဧ ေဗ ျှ ိီ ်္ ါွ ့ံ ြဲ ုဍ ူဓ းဂ ဒဎ ဖဇ ထဌ ခဃ လဠ ဘဋ ညဉ ာဦ ယဩ ရဪ",
            dict = null, hasCase = false, autoCorrect = false
        ),
        // кхмерский: раскладка NiDA
        L(
            "km", "KM", "ខ្មែរ", "Кхмерский", "km-KH",
            listOf("ឆ ឹ េ រ ត យ ុ ិ ោ ផ ៀ ឪ", "ា ស ដ ថ ង ហ ្ ក ល ើ ់", "ឋ ខ ច វ ប ន ម ។ ៊"),
            accents = "អឯឰឱឲឳ ។ៗ៕",
            shift = "ឆឈ ឹឺ េែ រឬ តទ យួ ុូ ិី ោៅ ផភ ៀឿ ឪឧ ាាំ សៃ ដឌ ថធ ងអ ហះ ្ញ កគ លឡ ើោះ ់៉ ឋឍ ខឃ ចជ វេះ បព នណ មំ ។៕ ៊ុះ",
            dict = null, hasCase = false, autoCorrect = false
        ),
        // лаосский: верхний ряд — буквы, которые на обычной лаосской клавиатуре стоят на цифрах
        L(
            "lo", "LO", "ລາວ", "Лаосский", "lo-LA",
            listOf("ຢ ຟ ໂ ຖ ຸ ູ ຄ ຕ ຈ ຂ ຊ ໍ", "ົ ໄ ຳ ພ ະ ິ ີ ຮ ນ ຍ ບ ລ", "ັ ຫ ກ ດ ເ ້ ່ າ ສ ວ ງ", "ຜ ປ ແ ອ ຶ ື ທ ມ ໃ ຝ"),
            shift = "ຫໜ ມໝ ້໊ ່໋ ຍຽ ໃຼ",
            dict = null, hasCase = false, autoCorrect = false
        ),
        // сингальский: раскладка Wijesekara
        L(
            "si", "SI", "සිංහල", "Сингальский", "si-LK",
            listOf("ු අ ැ ර එ හ ම ස ද ච ඤ", "් ි ා ෙ ට ය ව න ක ත", "ං ජ ඩ ඉ බ ප ල ග"),
            accents = "අආඇඈ එඒඓ ඔඕඖ ෙෛොෝෞ දඳ ඩඬ ගඟ ජඦ ංඃ",
            shift = "ුූ අඋ ැෑ රඍ එඔ හශ මඹ සෂ දධ චඡ ඤඥ ිී ාෘ ෙෆ ටඨ ය්‍ය වළු නණ කඛ තථ ංඞ ජඣ ඩඪ ඉඊ බභ පඵ ලළ ගඝ",
            dict = "si", hasCase = false
        ),
        L(
            "ps", "PS", "پښتو", "Пушту", "ps-AF",
            listOf("ض ص ث ق ف غ ع ه خ ح ج چ", "ش س ی ب ل ا ت ن م ک ګ", "ظ ط ز ر ذ د پ و ږ ژ"),
            "تټ دډ رړ سښ نڼ یۍېئ جځ حڅ اآ", dict = null, hasCase = false, rtl = true
        ),
        L(
            "ckb", "CKB", "کوردی", "Курдский (сорани)", "ckb-IQ",
            listOf("ق و ە ر ت ی ئ ح ۆ پ ع", "ا س ش د ف گ ھ ژ ک ل", "ز خ ج چ ڤ ب ن م غ"),
            "رڕ لڵ یێ", dict = null, hasCase = false, rtl = true
        ),
        L(
            "ug", "UG", "ئۇيغۇرچە", "Уйгурский", "ug-CN",
            listOf("چ ۋ ې ر ت ي ۇ ڭ و پ ف ج", "ھ س د ا ە ى ق ك ل گ خ", "ز ش غ ۈ ب ن م ۆ ژ"),
            "ىئ", dict = null, hasCase = false, rtl = true
        ),
        // языки России и соседей на кириллице: русская раскладка и ряд своих букв
        L("cv", "CV", "Чӑвашла", "Чувашский", "cv-RU", listOf("ӑӗҫӳ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("sah", "SAH", "Саха тыла", "Якутский", "sah-RU", listOf("ҕҥөһү", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("os", "OS", "Ирон", "Осетинский", "os-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), "аӕ", dict = null),
        L("ce", "CE", "Нохчийн", "Чеченский", "ce-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("kbd", "KBD", "Адыгэбзэ", "Кабардинский", "kbd-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("av", "AV", "Магӏарул", "Аварский", "av-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("udm", "UDM", "Удмурт", "Удмуртский", "udm-RU", listOf("ӝӟӥӧӵ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("mhr", "MHR", "Марий", "Марийский", "mhr-RU", listOf("ӓҥӧӱ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("kv", "KV", "Коми", "Коми", "kv-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), "иі оӧ", dict = null),
        L("bua", "BUA", "Буряад", "Бурятский", "bua-RU", listOf("үөһ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("tyv", "TYV", "Тыва", "Тувинский", "tyv-RU", listOf("ңөү", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("kjh", "KJH", "Хакас", "Хакасский", "kjh-RU", listOf("іғңӧӱӌ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("crh", "CRH", "Qırımtatar", "Крымскотатарский", "crh-UA", QWERTY, "cç gğ iı nñ oö sş uü", dict = null),
        L("gag", "GAG", "Gagauz", "Гагаузский", "gag-MD", QWERTY, "aä eê iı oö sş tţ uü", dict = null),
        // языки Европы на латинице
        L("oc", "OC", "Occitan", "Окситанский", "oc-FR", QWERTY, "aàá eèé iíï oòó uúü cç", dict = null),
        L("co", "CO", "Corsu", "Корсиканский", "co-FR", QWERTY, "aà eè iì oò uù", dict = null),
        L("ast", "AST", "Asturianu", "Астурийский", "ast-ES", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), "aá eé ií oó uúü hḥ lḷ", dict = null),
        L("rm", "RM", "Rumantsch", "Романшский", "rm-CH", QWERTZ, "aàä eèéë iì oòö uùü", dict = null),
        L("sc", "SC", "Sardu", "Сардинский", "sc-IT", QWERTY, "aà eè iì oò uù", dict = null),
        // Африка
        L("rw", "RW", "Kinyarwanda", "Киньяруанда", "rw-RW", QWERTY, dict = null),
        L("sn", "SN", "chiShona", "Шона", "sn-ZW", QWERTY, dict = null),
        L("ny", "NY", "Chichewa", "Чева (ньянджа)", "ny-MW", QWERTY, "wŵ", dict = null),
        L("st", "ST", "Sesotho", "Сесото", "st-ZA", QWERTY, dict = null),
        L("tn", "TN", "Setswana", "Тсвана", "tn-BW", QWERTY, "eê oô", dict = null),
        L("ig", "IG", "Igbo", "Игбо", "ig-NG", QWERTY, "iị oọ uụ nṅ", dict = null),
        L("om", "OM", "Afaan Oromoo", "Оромо", "om-ET", QWERTY, dict = null),
        L("ln", "LN", "Lingála", "Лингала", "ln-CD", QWERTY, "eɛé oɔó aá ií uú", dict = null),
        L("ak", "AK", "Twi", "Тви (акан)", "ak-GH", QWERTY, "eɛ oɔ nŋ", dict = null),
        L("ee", "EE", "Eʋegbe", "Эве", "ee-GH", QWERTY, "dɖ fƒ gɣ vʋ eɛ oɔ nŋ", dict = null),
        L("ff", "FF", "Pulaar", "Фула", "ff-SN", QWERTY, "bɓ dɗ nŋñ yƴ", dict = null),
        L("bm", "BM", "Bamanankan", "Бамбара", "bm-ML", QWERTY, "eɛ oɔ nɲŋ", dict = null),
        L("wo", "WO", "Wolof", "Волоф", "wo-SN", QWERTY, "aà eéë oó nñŋ", dict = null),
        L("kab", "KAB", "Taqbaylit", "Кабильский", "kab-DZ", QWERTY, "cč dḍ gǧɣ hḥ rṛ sṣ tṭ zẓ eɛ", dict = null),
        // Азия и Океания на латинице
        L("hmn", "HMN", "Hmoob", "Хмонг", "hmn", QWERTY, dict = null),
        L("sm", "SM", "Gagana Samoa", "Самоанский", "sm-WS", QWERTY, "aā eē iī oō uū", dict = null),
        L("to", "TO", "Lea faka-Tonga", "Тонганский", "to-TO", QWERTY, "aā eē iī oō uū", dict = null),
        L("fj", "FJ", "Vosa Vakaviti", "Фиджийский", "fj-FJ", QWERTY, dict = null),
        // Америка
        L("qu", "QU", "Runa Simi", "Кечуа", "qu-PE", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), dict = null),
        L("gn", "GN", "Avañeʼẽ", "Гуарани", "gn-PY", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnmʼ"), "aã eẽ iĩ oõ uũ yỹ", dict = null),
        L("bn", "BN", "বাংলা", "Бенгальский", "bn-IN", BENGALI_ROWS, accents = "আা ইি ঈী উু ঊূ এে ঐৈ ওো ঔৌ", shift = "আা ইি ঈী উু ঊূ এে ঐৈ ওো ঔৌ", dict = "bn", hasCase = false),
        L("bn-bd", "BD", "বাংলা (বাংলাদেশ)", "Бенгальский (Бангладеш)", "bn-BD", BENGALI_ROWS, accents = "আা ইি ঈী উু ঊূ এে ঐৈ ওো ঔৌ", shift = "আা ইি ঈী উু ঊূ এে ঐৈ ওো ঔৌ", dict = "bn", hasCase = false),
        L("bn-phonetic", "BN", "বাংলা (Avro)", "Бенгальский (фонетический)", "bn-BD", QWERTY, dict = "bn", hasCase = true, composer = Composer.BANGLA_PHONETIC, autoCorrect = false),
        indic("pa", "PA", "ਪੰਜਾਬੀ", "Панджаби", "pa-IN", 0x100, null),
        indic("gu", "GU", "ગુજરાતી", "Гуджарати", "gu-IN", 0x180, null),
        indic("or", "OR", "ଓଡ଼ିଆ", "Ория", "or-IN", 0x200, null),
        indic("ta", "TA", "தமிழ்", "Тамильский", "ta-IN", 0x280, "ta"),
        indic("te", "TE", "తెలుగు", "Телугу", "te-IN", 0x300, "te"),
        indic("kn", "KN", "ಕನ್ನಡ", "Каннада", "kn-IN", 0x380, null),
        indic("ml", "ML", "മലയാളം", "Малаялам", "ml-IN", 0x400, "ml"),
        L("zh", "中", "中文 · 拼音", "Китайский (пиньинь)", "zh-CN", QWERTY, dict = null, hasCase = false, composer = Composer.PINYIN, autoCorrect = false),
        L("zh-tw", "繁", "中文 · 繁體", "Китайский традиционный (пиньинь)", "zh-TW", QWERTY, dict = null, hasCase = false, composer = Composer.PINYIN, autoCorrect = false),
        L("ja", "あ", "日本語", "Японский (ромадзи → кана)", "ja-JP", QWERTY, dict = null, hasCase = false, composer = Composer.KANA, autoCorrect = false),
        L("br", "BR", "Brezhoneg", "Бретонский", "br-FR", QWERTY, "eê uùü nñ", dict = "br"),
        L("la", "LA", "Latina", "Латынь", "la", QWERTY, "aā eē iī oō uū", dict = null),
        L("lb", "LB", "Lëtzebuergesch", "Люксембургский", "lb-LU", QWERTZ, "eéëè aä uü", dict = null),
        L("fy", "FY", "Frysk", "Фризский", "fy-NL", QWERTY, "aâ eêé oô uûú", dict = null),
        L("fo", "FO", "Føroyskt", "Фарерский", "fo-FO", listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnmð"), "aá ií oó uú yý", dict = null),
        L("gd", "GD", "Gàidhlig", "Шотландский гэльский", "gd-GB", QWERTY, "aà eè iì oò uù", dict = null),
        L("ht", "HT", "Kreyòl", "Гаитянский креольский", "ht-HT", QWERTY, "aà eè oò", dict = null),
        L("mi", "MI", "Māori", "Маори", "mi-NZ", QWERTY, "aā eē iī oō uū", dict = null),
        L("haw", "HAW", "ʻŌlelo Hawaiʻi", "Гавайский", "haw-US", QWERTY, "aā eē iī oō uū", dict = null),
        L("so", "SO", "Soomaali", "Сомали", "so-SO", QWERTY, dict = null),
        L("yo", "YO", "Yorùbá", "Йоруба", "yo-NG", QWERTY, "eẹéè oọóò sṣ aáà iíì uúù", dict = null),
        L("ha", "HA", "Hausa", "Хауса", "ha-NG", QWERTY, "bɓ dɗ kƙ yƴ", dict = null),
        L("zu", "ZU", "isiZulu", "Зулу", "zu-ZA", QWERTY, dict = null),
        L("xh", "XH", "isiXhosa", "Коса", "xh-ZA", QWERTY, dict = null),
        L("jv", "JV", "Jawa", "Яванский", "jv-ID", QWERTY, "eéè", dict = null),
        L("su", "SU", "Sunda", "Сунданский", "su-ID", QWERTY, "eé", dict = null),
        L("ceb", "CEB", "Cebuano", "Себуанский", "ceb-PH", QWERTY, dict = null),
        L("mg", "MG", "Malagasy", "Малагасийский", "mg-MG", QWERTY, "oô", dict = null),
        L("tk", "TK", "Türkmen", "Туркменский", "tk-TM", listOf("qwertyuiopňä", "asdfghjklşü", "zxcvbnmçöý"), "zž", dict = null),
        L("ku", "KU", "Kurdî", "Курдский (курманджи)", "ku-TR", QWERTY, "eê iî uû cç sş", dict = null),
        // эфиопское письмо: латиница превращается в слоги (sel → ሰል, selam → ሰላም), см. Ethiopic.
        // Мелкая подпись и удержание — сам слог: его можно вставить и сразу
        L(
            "am", "AM", "አማርኛ", "Амхарский", "am-ET", QWERTY, ETHIOPIC_ACCENTS,
            dict = "am", hasCase = false, composer = Composer.ETHIOPIC, autoCorrect = false
        ),
        L(
            "ti", "TI", "ትግርኛ", "Тигринья", "ti-ER", QWERTY, ETHIOPIC_ACCENTS,
            dict = "ti", hasCase = false, composer = Composer.ETHIOPIC, autoCorrect = false
        ),
        // ---- языки России и соседей (кириллица)
        L("myv", "MYV", "Эрзянь", "Эрзянский", "myv-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("mdf", "MDF", "Мокшень", "Мокшанский", "mdf-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), "аӓ ыә", dict = null),
        L("xal", "XAL", "Хальмг", "Калмыцкий", "xal-RU", listOf("әҗңөүһ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("alt", "ALT", "Алтай", "Алтайский", "alt-RU", listOf("јҥӧӱ", RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("krc", "KRC", "Къарачай-Малкъар", "Карачаево-балкарский", "krc-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), "уў", dict = null),
        L("kum", "KUM", "Къумукъ", "Кумыкский", "kum-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), dict = null),
        L("nog", "NOG", "Ногай", "Ногайский", "nog-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"), "аӓ оӧ уӱ", dict = null),
        L("ady", "ADY", "Адыгабзэ", "Адыгейский", "ady-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("inh", "INH", "Гӏалгӏай", "Ингушский", "inh-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("lez", "LEZ", "Лезги", "Лезгинский", "lez-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("dar", "DAR", "Дарган", "Даргинский", "dar-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("lbe", "LBE", "Лакку", "Лакский", "lbe-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("tab", "TAB", "Табасаран", "Табасаранский", "tab-RU", listOf(RU_ROWS_1 + "ъ", RU_ROWS_2 + "ӏ", RU_ROWS_3 + "ё"), dict = null),
        L("ab", "AB", "Аԥсуа", "Абхазский", "ab-GE", listOf("ҕҙҟҭҳҷҽҿ", RU_ROWS_1 + "ъ", RU_ROWS_2 + "ԥ", RU_ROWS_3 + "ә"), dict = null),
        L("kaa", "KAA", "Qaraqalpaq", "Каракалпакский", "kaa-UZ", QWERTY, "aá gǵ iı nń oó uú", dict = null),
        // ---- Европа (латиница)
        L("hsb", "HSB", "Hornjoserbšćina", "Верхнелужицкий", "hsb-DE", QWERTZ, "cčć eě lł nń oó rř sš zž", dict = null),
        L("dsb", "DSB", "Dolnoserbšćina", "Нижнелужицкий", "dsb-DE", QWERTZ, "cčć eě lł nń oó rŕ sšś zžź", dict = null),
        L("szl", "SZL", "Ślōnsko", "Силезский", "szl-PL", QWERTY, "aã oōôõŏ uů cć lł nń sś zżź", dict = null),
        L("csb", "CSB", "Kaszëbsczi", "Кашубский", "csb-PL", QWERTY, "aąã eéë oòóô uù lł nń zż", dict = null),
        L("se", "SE", "Davvisámegiella", "Северносаамский", "se-NO", listOf("áqwertyuiopå", "asdfghjklöä", "zčŧcvbnmđŋš"), "zž", dict = null),
        L("kl", "KL", "Kalaallisut", "Гренландский", "kl-GL", listOf("qwertyuiopå", "asdfghjklæø", "zxcvbnm"), dict = null),
        L("wa", "WA", "Walon", "Валлонский", "wa-BE", listOf("azertyuiop", "qsdfghjklm", "wxcvbn"), "aâå eèéêë iî oô uû", dict = null),
        L("li", "LI", "Limburgs", "Лимбургский", "li-NL", QWERTY, "eèéë oó", dict = null),
        L("scn", "SCN", "Sicilianu", "Сицилийский", "scn-IT", QWERTY, "aàâ eèê iìî oòô uùû", dict = null),
        L("vec", "VEC", "Vèneto", "Венетский", "vec-IT", QWERTY, "aà eèé iì oòó uù", dict = null),
        L("fur", "FUR", "Furlan", "Фриульский", "fur-IT", QWERTY, "aàâ eèê iìî oòô uùû cç", dict = null),
        L("lij", "LIJ", "Lìgure", "Лигурский", "lij-IT", QWERTY, "aàâ eèéê iì oòóô uùû", dict = null),
        L("an", "AN", "Aragonés", "Арагонский", "an-ES", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), "aá eé ií oó uúü", dict = null),
        L("ia", "IA", "Interlingua", "Интерлингва", "ia-001", QWERTY, dict = null),
        L("io", "IO", "Ido", "Идо", "io-001", QWERTY, dict = null),
        // ---- Африка, Океания, Америка (латиница)
        L("lg", "LG", "Luganda", "Луганда", "lg-UG", QWERTY, "nŋ", dict = null),
        L("rn", "RN", "Ikirundi", "Кирунди", "rn-BI", QWERTY, dict = null),
        L("ki", "KI", "Gĩkũyũ", "Кикуйю", "ki-KE", QWERTY, "iĩ uũ", dict = null),
        L("nso", "NSO", "Sepedi", "Северный сото", "nso-ZA", QWERTY, "eê oô sš", dict = null),
        L("ss", "SS", "SiSwati", "Свати", "ss-SZ", QWERTY, dict = null),
        L("ve", "VE", "Tshivenḓa", "Венда", "ve-ZA", QWERTY, "dḓ lḽ nṋṅ tṱ", dict = null),
        L("ts", "TS", "Xitsonga", "Тсонга", "ts-ZA", QWERTY, dict = null),
        L("sg", "SG", "Sängö", "Санго", "sg-CF", QWERTY, "aâä eêë iîï oôö uûü", dict = null),
        L("kg", "KG", "Kikongo", "Конго", "kg-CD", QWERTY, dict = null),
        L("tpi", "TPI", "Tok Pisin", "Ток-писин", "tpi-PG", QWERTY, dict = null),
        L("bi", "BI", "Bislama", "Бислама", "bi-VU", QWERTY, dict = null),
        L("ty", "TY", "Reo Tahiti", "Таитянский", "ty-PF", QWERTY, "aā eē iī oō uū", dict = null),
        L("ch", "CH", "Chamoru", "Чаморро", "ch-GU", QWERTY, "aå nñ", dict = null),
        L("ay", "AY", "Aymar aru", "Аймара", "ay-BO", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), "aä iï uü", dict = null),
        L("nah", "NAH", "Nāhuatl", "Науатль", "nah-MX", QWERTY, "aā eē iī oō", dict = null),
        L("pap", "PAP", "Papiamentu", "Папьяменто", "pap-CW", listOf("qwertyuiop", "asdfghjklñ", "zxcvbnm"), "aá eèé ií oòó uùúü", dict = null),
        // ---- Азия: письменности
        L(
            "sd", "SD", "سنڌي", "Синдхи", "sd-PK",
            listOf("ق ص ي ر ت ٽ ث ع ڳ و ڦ", "ا س د ف گ ه ج ڪ ل ک", "ز خ ط ڄ ب ن م ڇ چ"),
            "دڏڌڊڍ جڃڄ بٻڀ نڻ گڱ ڪک اآ يئ", dict = null, hasCase = false, rtl = true
        ),
        L(
            "dv", "DV", "ދިވެހި", "Мальдивский", "dv-MV",
            listOf("ަ ާ ި ީ ު ޫ ެ ޭ ޮ ޯ ް", "ހ ށ ނ ރ ބ ޅ ކ އ", "ވ މ ފ ދ ތ ލ ގ ޏ", "ސ ޑ ޒ ޓ ޔ ޕ ޖ ޗ"),
            "ހޙޚ ތޘ ޒޛޜޡ ސޝޞ ދޟ ޓޠ އޢ ގޣ ކޤ ވޥ",
            dict = null, hasCase = false, rtl = true, autoCorrect = false
        ),
        L(
            "bo", "BO", "བོད་ཡིག", "Тибетский", "bo-CN",
            listOf("ཀ ཁ ག ང ཅ ཆ ཇ ཉ ཏ ཐ", "ད ན པ ཕ བ མ ཙ ཚ ཛ ཝ", "ཞ ཟ འ ཡ ར ལ ཤ ས ཧ ཨ", "ི ུ ེ ོ ་ ། ྱ ྲ ླ"),
            shift = "ཀྐ ཁྑ གྒ ངྔ ཅྕ ཆྖ ཇྗ ཉྙ ཏྟ ཐྠ དྡ ནྣ པྤ ཕྥ བྦ མྨ ཙྩ ཚྪ ཛྫ ཝྭ ཞྮ ཟྯ འྰ ཡྻ རྼ ལླ ཤྵ སྶ ཧྷ ཨྸ",
            dict = null, hasCase = false, autoCorrect = false
        ),
        L("yi", "YI", "ייִדיש", "Идиш", "yi-001", listOf("קראטוןםפ", "שדגכעיחלךף", "זסבהנמצתץ"), "אאַאָ ווּװױ ייִײײַ פפּפֿ ככּ ששׂ תתּ", dict = null, hasCase = false, rtl = true),
        indic("sa", "SA", "संस्कृतम्", "Санскрит", "sa-IN", 0, null),
        indic("mai", "MAI", "मैथिली", "Майтхили", "mai-IN", 0, null),
        indic("as", "AS", "অসমীয়া", "Ассамский", "as-IN", 0x80, null),
        L(
            "ko", "KO", "한국어", "Корейский", "ko-KR",
            listOf("ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ", "ㅋㅌㅊㅍㅠㅜㅡ"),
            shift = "ㅂㅃ ㅈㅉ ㄷㄸ ㄱㄲ ㅅㅆ ㅐㅒ ㅔㅖ",
            dict = "ko", hasCase = false, composer = Composer.HANGUL, autoCorrect = false
        )
    )

    /** Языки из плагинов (поле "languages"). */
    var extra by mutableStateOf<List<KeyboardLanguage>>(emptyList())

    val all: List<KeyboardLanguage> get() = builtIn + extra.filter { e -> builtIn.none { it.id == e.id } }

    fun byId(id: String): KeyboardLanguage? = (extra.firstOrNull { it.id == id } ?: builtIn.firstOrNull { it.id == id })?.let(::withUser)

    /** Язык без своей раскладки — как он задан в приложении или плагине. */
    fun original(id: String): KeyboardLanguage? = extra.firstOrNull { it.id == id } ?: builtIn.firstOrNull { it.id == id }

    fun enabled(settings: KeyboardSettings): List<KeyboardLanguage> {
        applyUserLayouts(settings.langLayouts)
        return settings.languages.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().mapNotNull(::byId)
            .ifEmpty { listOf(RU, EN).map(::withUser) }
    }

    /**
     * Язык словаря для автодополнения и свайп-набора: если в настройках выбран другой язык
     * (например, Hinglish) с совместимой латинской раскладкой, подменяем словарь при наборе на QWERTY.
     */
    fun resolvePredictionLanguage(layoutLang: KeyboardLanguage, glideLanguage: String): KeyboardLanguage {
        val choice = glideLanguage.trim()
        if (choice.isEmpty() || choice.equals("AUTO", ignoreCase = true)) return layoutLang
        val target = original(choice) ?: return layoutLang
        if (target.id == layoutLang.id) return layoutLang
        val layoutLetters = layoutLang.keyPositions.keys.filterTo(HashSet()) { it.isLetter() }
        val isLatinLayout = ('a'..'z').count { it in layoutLetters } >= 20
        val targetLetters = target.keyPositions.keys.filterTo(HashSet()) { it.isLetter() }
        val isLatinTarget = target.dict == "hinglish" || ('a'..'z').count { it in targetLetters } >= 20
        if (isLatinLayout && isLatinTarget && layoutLang.composer == Composer.NONE && target.composer == Composer.NONE) {
            return KeyboardLanguage(
                id = target.id,
                label = layoutLang.label,
                spaceLabel = layoutLang.spaceLabel,
                title = target.title,
                locale = target.locale,
                rows = layoutLang.rows,
                shiftMap = layoutLang.shiftMap,
                accents = if (target.accents.isNotEmpty()) target.accents else layoutLang.accents,
                dict = target.dict,
                hasCase = layoutLang.hasCase,
                composer = layoutLang.composer,
                autoCorrect = target.autoCorrect,
                rtl = layoutLang.rtl,
                fromPlugin = layoutLang.fromPlugin,
                customLayout = layoutLang.customLayout
            )
        }
        return layoutLang
    }

    // ------------------------------------------------------------------ свои раскладки

    @Volatile private var userRaw = ""
    /** Код языка → ряды своей раскладки (настройка "lang_layouts"). */
    @Volatile var userRows: Map<String, List<List<String>>> = emptyMap()
        private set
    private val userCache = HashMap<String, Pair<KeyboardLanguage, KeyboardLanguage>>()

    @Synchronized
    fun applyUserLayouts(raw: String) {
        if (raw == userRaw) return
        userRows = parseUserLayouts(raw)
        userCache.clear()
        userRaw = raw
    }

    fun parseUserLayouts(raw: String): Map<String, List<List<String>>> = runCatching {
        if (raw.isBlank()) return emptyMap()
        val o = JSONObject(raw)
        o.keys().asSequence().mapNotNull { id ->
            val saved = o.optJSONArray(id) ?: return@mapNotNull null
            val rows = (0 until saved.length()).mapNotNull { index ->
                when (val row = saved.opt(index)) {
                    is JSONArray -> (0 until row.length()).mapNotNull { row.opt(it) as? String }.takeIf { keys -> keys.none { it.isBlank() } }
                    is String -> parseRowText(row)
                    else -> null
                }?.takeIf { it.isNotEmpty() }
            }
            if (rows.size in 1..5 && rows.all { it.size <= 14 }) id to rows else null
        }.toMap()
    }.getOrDefault(emptyMap())

    /** Язык со своей раскладкой, если она задана; иначе он сам. */
    @Synchronized
    fun withUser(lang: KeyboardLanguage): KeyboardLanguage {
        val base = original(lang.id) ?: lang
        val rows = userRows[base.id] ?: return base
        val cached = userCache[base.id]
        if (cached?.first === base) return cached.second
        return base.withRows(rows).also { userCache[base.id] = base to it }
    }

    /** «qwerty» — по символу, «sh ch q» — по клавишам, ["sh"] — одна клавиша. */
    fun rowToText(row: List<String>): String {
        val spaced = row.joinToString(" ")
        val compact = row.joinToString("")
        return when {
            parseRowText(compact) == row -> compact
            parseRowText(spaced) == row -> spaced
            else -> JSONArray(row).toString()
        }
    }

    fun parseRowText(text: String): List<String> {
        val row = text.trim()
        if (row.startsWith('[') && row.endsWith(']')) {
            runCatching {
                val keys = JSONArray(row)
                (0 until keys.length()).map { keys.get(it) as String }.takeIf { it.none(String::isBlank) }
            }.getOrNull()?.let { return it }
        }
        return if (row.any(Char::isWhitespace)) row.split(Regex("\\s+")).filter { it.isNotBlank() } else r(row)
    }

    /** Готовые раскладки: известные латинские и кириллические и раскладки всех языков. */
    val presets: List<Pair<String, List<String>>> by lazy {
        listOf(
            "QWERTY" to QWERTY,
            "QWERTZ" to QWERTZ,
            "AZERTY" to listOf("azertyuiop", "qsdfghjklm", "wxcvbn"),
            "Colemak" to listOf("qwfpgjluy", "arstdhneio", "zxcvbkm"),
            "Dvorak" to listOf("pyfgcrl", "aoeuidhtns", "qjkxbmwvz"),
            "ЙЦУКЕН" to listOf(RU_ROWS_1, RU_ROWS_2, RU_ROWS_3),
            "ЙЦУКЕН + ё ъ" to listOf(RU_ROWS_1 + "ъ", RU_ROWS_2, RU_ROWS_3 + "ё"),
            "ЯВЕРТЫ (фонетическая)" to listOf("явертыуиопшщ", "асдфгчйклэю", "зьцжбнмх")
        )
    }

    /** Язык из плагина: { "id", "name", "label", "locale", "rows": ["...", ...], "shift": {..}, "variants": {..} }. */
    fun parse(o: JSONObject, pluginId: String): KeyboardLanguage {
        val id = o.optString("id").trim().lowercase()
        require(Regex("^[a-z]{2,3}([-_][a-z0-9]{2,8})?$").matches(id)) { "languages: id вида «xx» или «xx-yy»" }
        val rowsArr = o.optJSONArray("rows") ?: throw IllegalArgumentException("languages.$id: нужны rows")
        require(rowsArr.length() in 1..5) { "languages.$id: от 1 до 5 рядов" }
        val rows = (0 until rowsArr.length()).map { i ->
            val v = rowsArr.get(i)
            if (v is org.json.JSONArray) (0 until min(v.length(), 14)).map { v.optString(it) }.filter { it.isNotEmpty() }
            else r(v.toString()).take(14)
        }.filter { it.isNotEmpty() }
        val shift = HashMap<String, String>()
        o.optJSONObject("shift")?.let { s -> s.keys().forEach { k -> shift[k] = s.optString(k) } }
        val accents = HashMap<String, List<String>>()
        o.optJSONObject("variants")?.let { s ->
            s.keys().forEach { k -> s.optJSONArray(k)?.let { a -> accents[k] = (0 until min(a.length(), 12)).map { a.optString(it) } } }
        }
        val name = o.optString("name", id).take(30)
        return KeyboardLanguage(
            id = id,
            label = o.optString("label", id.take(2).uppercase()).take(4),
            spaceLabel = name,
            title = o.optString("title", name).take(30),
            locale = o.optString("locale", id),
            rows = rows,
            shiftMap = shift,
            accents = accents,
            dict = if (o.isNull("dictionary")) null else o.optString("dictionary").takeIf { it.isNotBlank() },
            hasCase = o.optBoolean("hasCase", shift.isEmpty()),
            composer = Composer.NONE,
            autoCorrect = o.optBoolean("autoCorrect", true),
            rtl = o.optBoolean("rtl", false),
            fromPlugin = pluginId
        )
    }

    /** Варианты при удержании: главный (цифра в верхнем ряду или первая буква с диакритикой) встаёт по центру. */
    fun variantsFor(lang: KeyboardLanguage, key: String, digit: String?): List<String>? {
        val acc = lang.accents[key].orEmpty()
        val shifted = lang.shiftMap[key]
        val primary: String
        val others = ArrayList<String>()
        when {
            digit != null -> {
                primary = digit
                others += key
                if (shifted != null && !lang.hasCase) others += shifted
                others += acc
            }
            acc.isNotEmpty() -> {
                primary = acc.first()
                others += key
                others += acc.drop(1)
            }
            shifted != null && !lang.hasCase -> {
                primary = shifted
                others += key
            }
            else -> return null
        }
        val list = others.distinct().filter { it != primary }.take(8).toMutableList()
        list.add(min((list.size + 1) / 2, list.size), primary)
        return list
    }

    internal const val ZERO_WIDTH_NON_JOINER = '\u200C'
    internal const val PERSIAN_HALF_SPACE_LABEL = "نیم‌فاصله"

    /** Служебная клавиша в последнем ряду и отступы по краям коротких рядов. */
    fun buildRows(lang: KeyboardLanguage): List<KeyRow> {
        val widest = max(10, lang.rows.maxOf { it.size })
        val last = lang.rows.lastIndex
        val digits = if (lang.id == "fa") "۱۲۳۴۵۶۷۸۹۰" else "1234567890"
        return lang.rows.mapIndexed { ri, row ->
            val keys = ArrayList<KeyModel>()
            val digitRow = ri == 0 && row.size >= 8
            val models = row.mapIndexed { ci, k ->
                val digit = if (digitRow && ci < 10) digits[ci].toString() else null
                KeyModel(
                    label = k,
                    upperLabel = lang.shiftMap[k],
                    langVariants = variantsFor(lang, k, digit)
                )
            }
            if (ri == last) {
                val noShiftArabic = (lang.id == "ar" || lang.id == "ar-eg") && lang.shiftMap.isEmpty()
                // совпадает с englishLetters (0.45 / 1.35 / 1.55), чтобы при смене EN ↔ ZH/JA и др. QWERTY клавиши не «прыгали»
                val qwerty7 = widest == 10 && row.size == 7 && !noShiftArabic
                val side = if (qwerty7) 1.35f else max(1.2f, (widest - row.size) / 2f)
                if (!noShiftArabic) {
                    keys += if (lang.id == "fa") {
                        KeyModel(PERSIAN_HALF_SPACE_LABEL, weight = side, output = ZERO_WIDTH_NON_JOINER.toString(),
                            customVariants = emptyList())
                    } else KeyModel("⇧", KeyType.SHIFT, side)
                }
                keys += models
                val backW = when {
                    noShiftArabic -> max(1.3f, (widest - row.size).toFloat() + 0.3f)
                    qwerty7 -> 1.55f
                    else -> side + 0.1f
                }
                keys += KeyModel("⌫", KeyType.BACKSPACE, backW)
            } else {
                val pad = if (widest == 10 && row.size == 9) 0.45f else (widest - row.size) / 2f
                if (pad > 0f) keys += KeyModel("", KeyType.SPACER, pad)
                keys += models
                if (pad > 0f) keys += KeyModel("", KeyType.SPACER, pad)
            }
            KeyRow(keys)
        }
    }
}

// ----------------------------------------------------------------------------- хангыль

object Hangul {
    private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    private const val JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
    private const val JONG = "\u0000ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
    private val VOWEL_PAIRS = mapOf("ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ')
    private val FINAL_PAIRS = mapOf(
        "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ',
        "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ'
    )
    private val FINAL_SPLIT = FINAL_PAIRS.entries.associate { (k, v) -> v to (k[0] to k[1]) }

    fun isJamo(c: Char) = c in 'ㄱ'..'ㅣ'

    /** Последовательность букв 2-beolsik → слоги: ㅎㅏㄴㄱㅡㄹ → 한글. */
    fun compose(raw: String): String {
        val out = StringBuilder()
        var l = -1
        var v = -1
        var t = 0
        fun flush() {
            when {
                l >= 0 && v >= 0 -> out.append((0xAC00 + (l * 21 + v) * 28 + t).toChar())
                l >= 0 -> out.append(CHO[l])
                v >= 0 -> out.append(JUNG[v])
            }
            l = -1; v = -1; t = 0
        }
        for (c in raw) {
            if (!isJamo(c)) {
                flush(); out.append(c); continue
            }
            val ci = CHO.indexOf(c)
            val vi = JUNG.indexOf(c)
            if (vi < 0) { // согласная
                when {
                    v < 0 -> { flush(); l = ci }
                    l < 0 -> { flush(); l = ci }
                    t == 0 -> {
                        val ti = JONG.indexOf(c)
                        if (ti > 0) t = ti else { flush(); l = ci }
                    }
                    else -> {
                        val pair = FINAL_PAIRS["${JONG[t]}$c"]
                        if (pair != null) t = JONG.indexOf(pair) else { flush(); l = ci }
                    }
                }
            } else { // гласная
                when {
                    v < 0 -> v = vi
                    t == 0 -> {
                        val pair = VOWEL_PAIRS["${JUNG[v]}$c"]
                        if (pair != null) v = JUNG.indexOf(pair) else { flush(); v = vi }
                    }
                    else -> {
                        // последняя согласная уходит в начало нового слога: 한+ㅏ → 하나
                        val fin = JONG[t]
                        val split = FINAL_SPLIT[fin]
                        val moved: Char
                        if (split != null) { t = JONG.indexOf(split.first); moved = split.second } else { t = 0; moved = fin }
                        flush()
                        l = CHO.indexOf(moved)
                        v = vi
                    }
                }
            }
        }
        flush()
        return out.toString()
    }
}

// ----------------------------------------------------------------------------- Telex

/** Telex: aa→â, aw→ă, ee→ê, oo→ô, ow→ơ, uw/w→ư, uow→ươ, dd→đ; свободный порядок, отмена двойным нажатием, тоны s f r x j и z. */
object Telex {
    private const val BASE = "aăâeêioôơuưy"
    private val TONES = listOf(
        "aăâeêioôơuưy",
        "áắấéếíóốớúứý", // s
        "àằầèềìòồờùừỳ", // f
        "ảẳẩẻểỉỏổởủửỷ", // r
        "ãẵẫẽễĩõỗỡũữỹ", // x
        "ạặậẹệịọộợụựỵ"  // j
    )
    private const val TONE_KEYS = "sfrxj"
    private val VALID_CODAS = setOf("", "c", "ch", "m", "n", "ng", "nh", "p", "t")

    private fun splitTone(c: Char): Pair<Char, Int> {
        val lower = c.lowercaseChar()
        for ((ti, row) in TONES.withIndex()) {
            val i = row.indexOf(lower)
            if (i >= 0) return BASE[i] to ti
        }
        return lower to -1
    }

    private fun withTone(base: Char, tone: Int, upper: Boolean): Char {
        val i = BASE.indexOf(base)
        val c = if (i < 0 || tone <= 0) base else TONES[tone][i]
        return if (upper) c.uppercaseChar() else c
    }

    private fun isVowel(c: Char) = splitTone(c).first in BASE

    /** Начало гласного ядра (пропуская u в qu и i в gi, если за ними есть гласная). */
    private fun nucleusStart(w: CharSequence): Int {
        if (w.length > 2) {
            val c0 = w[0].lowercaseChar()
            val c1 = splitTone(w[1]).first
            if (((c0 == 'q' && c1 == 'u') || (c0 == 'g' && c1 == 'i')) && isVowel(w[2])) return 2
        }
        return 0
    }

    private fun vowelCluster(w: CharSequence): IntRange? {
        val start = nucleusStart(w)
        var end = w.length - 1
        while (end >= start && !isVowel(w[end])) end--
        if (end < start) return null
        var begin = end
        while (begin - 1 >= start && isVowel(w[begin - 1])) begin--
        return begin..end
    }

    private fun hasValidCoda(w: CharSequence, cluster: IntRange): Boolean {
        if (cluster.last >= w.length - 1) return true
        return w.substring(cluster.last + 1).lowercase() in VALID_CODAS
    }

    private fun setBase(w: StringBuilder, idx: Int, newBase: Char) {
        val (_, tone) = splitTone(w[idx])
        w.setCharAt(idx, withTone(newBase, tone.coerceAtLeast(0), w[idx].isUpperCase()))
    }

    private fun findTone(w: CharSequence): Pair<Int, Int> {
        for (i in 0 until w.length) {
            val (_, t) = splitTone(w[i])
            if (t > 0) return i to t
        }
        return -1 to 0
    }

    private fun repositionTone(w: StringBuilder) {
        val (tonedIdx, toneVal) = findTone(w)
        if (tonedIdx < 0) return
        val target = tonePosition(w)
        if (target >= 0 && target != tonedIdx) {
            val (oldBase, _) = splitTone(w[tonedIdx])
            w.setCharAt(tonedIdx, withTone(oldBase, 0, w[tonedIdx].isUpperCase()))
            val (newBase, _) = splitTone(w[target])
            w.setCharAt(target, withTone(newBase, toneVal, w[target].isUpperCase()))
        }
    }

    fun compose(raw: String): String {
        val w = StringBuilder()
        val standaloneW = HashSet<Int>()
        var lastWTargets: List<Int> = emptyList()
        var wUndone = false
        val circumflexUndone = HashSet<Char>()
        var dUndone = false
        val toneUndone = HashSet<Int>()

        for (ch in raw) {
            val lower = ch.lowercaseChar()
            val up = ch.isUpperCase()

            // --- Модификатор w (роговой знак / бревис / самостоятельная ư и отмена двойным w) ---
            if (lower == 'w') {
                if (!wUndone) {
                    val cluster = vowelCluster(w)
                    if (cluster != null && hasValidCoda(w, cluster)) {
                        val bases = cluster.map { splitTone(w[it]).first }
                        var applied = false

                        // uo + w → ươ (truongwf → trường, nuocws → nước, uowf → ườ, nguoiwf → người)
                        for (k in 0 until bases.size - 1) {
                            if (bases[k] == 'u' && bases[k + 1] == 'o') {
                                val i1 = cluster.first + k
                                val i2 = i1 + 1
                                setBase(w, i1, 'ư')
                                setBase(w, i2, 'ơ')
                                lastWTargets = listOf(i1, i2)
                                repositionTone(w)
                                applied = true
                                break
                            }
                        }
                        // ưo + w → ươ (wow → ươ, wowf → ườ, wowfi → ười)
                        if (!applied) {
                            for (k in 0 until bases.size - 1) {
                                if (bases[k] == 'ư' && bases[k + 1] == 'o') {
                                    val i2 = cluster.first + k + 1
                                    setBase(w, i2, 'ơ')
                                    lastWTargets = listOf(i2)
                                    repositionTone(w)
                                    applied = true
                                    break
                                }
                            }
                        }
                        // oa + w → oă (hoacwj → hoặc, xoanws → xoắn)
                        if (!applied) {
                            for (k in 0 until bases.size - 1) {
                                if (bases[k] == 'o' && bases[k + 1] == 'a') {
                                    val i2 = cluster.first + k + 1
                                    setBase(w, i2, 'ă')
                                    lastWTargets = listOf(i2)
                                    repositionTone(w)
                                    applied = true
                                    break
                                }
                            }
                        }
                        // ua / ui / uu + w → ưa / ưi / ưu (cuawr → cửa, guiwr → gửi, luuw → lưu)
                        if (!applied) {
                            for (k in 0 until bases.size - 1) {
                                if (bases[k] == 'u' && bases[k + 1] in "aiu") {
                                    val i1 = cluster.first + k
                                    setBase(w, i1, 'ư')
                                    lastWTargets = listOf(i1)
                                    repositionTone(w)
                                    applied = true
                                    break
                                }
                            }
                        }
                        // Одиночные a/o/u и oi (angw → ăng, tramw → trăm, namws → nắm, quow → quơ, moiw → mơi)
                        if (!applied) {
                            for (k in bases.lastIndex downTo 0) {
                                val replacement = when (bases[k]) {
                                    'a' -> 'ă'
                                    'o' -> 'ơ'
                                    'u' -> 'ư'
                                    else -> null
                                }
                                if (replacement != null) {
                                    val idx = cluster.first + k
                                    setBase(w, idx, replacement)
                                    lastWTargets = listOf(idx)
                                    repositionTone(w)
                                    applied = true
                                    break
                                }
                            }
                        }
                        if (applied) continue

                        // Отмена двойным нажатием w:
                        // 1) самостоятельная w → ư, затем w → w (W → Ư, Ww/WW → W)
                        val lastIdx = w.length - 1
                        if (lastIdx in standaloneW && splitTone(w[lastIdx]).first == 'ư') {
                            w.setCharAt(lastIdx, if (w[lastIdx].isUpperCase()) 'W' else 'w')
                            standaloneW.remove(lastIdx)
                            lastWTargets = emptyList()
                            wUndone = true
                            continue
                        }
                        // 2) отмена последнего модификатора w (uww → uw, oww → ow, aww → aw, uoww → uow, woww → ưow, nuocww → nuocw)
                        val undoTargets = lastWTargets.filter { it in cluster && splitTone(w[it]).first in "ăơư" }
                            .ifEmpty { cluster.filter { splitTone(w[it]).first in "ăơư" && it !in standaloneW } }
                        if (undoTargets.isNotEmpty()) {
                            for (idx in undoTargets) {
                                val orig = when (splitTone(w[idx]).first) {
                                    'ă' -> 'a'
                                    'ơ' -> 'o'
                                    'ư' -> 'u'
                                    else -> continue
                                }
                                setBase(w, idx, orig)
                            }
                            lastWTargets = emptyList()
                            wUndone = true
                            repositionTone(w)
                            w.append(ch)
                            continue
                        }
                    } else if (cluster == null) {
                        // Самостоятельная ư (в начале слова или после начальной согласной: w → ư, nw → nư)
                        w.append(if (up) 'Ư' else 'ư')
                        standaloneW.add(w.length - 1)
                        lastWTargets = emptyList()
                        continue
                    }
                }
                w.append(ch)
                continue
            }

            // --- Циркумфлекс aa→â, ee→ê, oo→ô (в том числе отложенный) и отмена двойным нажатием ---
            if (lower in "aeo" && lower !in circumflexUndone) {
                val circumflex = when (lower) {
                    'a' -> 'â'
                    'e' -> 'ê'
                    else -> 'ô'
                }
                val cluster = vowelCluster(w)
                if (cluster != null && hasValidCoda(w, cluster)) {
                    var idx = -1
                    for (i in cluster.last downTo cluster.first) {
                        if (splitTone(w[i]).first == lower) { idx = i; break }
                    }
                    if (idx >= 0) {
                        setBase(w, idx, circumflex)
                        repositionTone(w)
                        continue
                    }
                    var undoIdx = -1
                    for (i in cluster.last downTo cluster.first) {
                        if (splitTone(w[i]).first == circumflex) { undoIdx = i; break }
                    }
                    if (undoIdx >= 0) {
                        setBase(w, undoIdx, lower)
                        circumflexUndone.add(lower)
                        repositionTone(w)
                        w.append(ch)
                        continue
                    }
                }
            }

            // --- dd → đ (в том числе отложенная в слоге, начинающемся с d) и отмена ddd → dd ---
            if (lower == 'd' && !dUndone && w.isNotEmpty()) {
                val first = w[0].lowercaseChar()
                val cluster = if (w.length > 1) vowelCluster(w) else null
                val ready = w.length == 1 || (cluster != null && hasValidCoda(w, cluster))
                if (first == 'd' && ready) {
                    w.setCharAt(0, if (w[0].isUpperCase()) 'Đ' else 'đ')
                    continue
                }
                if (first == 'đ' && ready) {
                    w.setCharAt(0, if (w[0].isUpperCase()) 'D' else 'd')
                    dUndone = true
                    w.append(ch)
                    continue
                }
            }

            // --- Тоны s f r x j и снятие тона z ---
            val tone = TONE_KEYS.indexOf(lower) + 1
            if ((tone > 0 && tone !in toneUndone) || lower == 'z') {
                val cluster = vowelCluster(w)
                if (cluster != null && hasValidCoda(w, cluster)) {
                    val (tonedIdx, curTone) = findTone(w)
                    if (lower == 'z') {
                        if (tonedIdx >= 0) {
                            val (b, _) = splitTone(w[tonedIdx])
                            w.setCharAt(tonedIdx, withTone(b, 0, w[tonedIdx].isUpperCase()))
                            continue
                        }
                    } else {
                        val pos = tonePosition(w)
                        if (pos >= 0) {
                            if (curTone == tone) {
                                // повтор тона — снять его и напечатать букву
                                val (b, _) = splitTone(w[tonedIdx])
                                w.setCharAt(tonedIdx, withTone(b, 0, w[tonedIdx].isUpperCase()))
                                toneUndone.add(tone)
                                w.append(ch)
                            } else {
                                if (tonedIdx >= 0 && tonedIdx != pos) {
                                    val (ob, _) = splitTone(w[tonedIdx])
                                    w.setCharAt(tonedIdx, withTone(ob, 0, w[tonedIdx].isUpperCase()))
                                }
                                val (nb, _) = splitTone(w[pos])
                                w.setCharAt(pos, withTone(nb, tone, w[pos].isUpperCase()))
                            }
                            continue
                        }
                    }
                }
            }

            w.append(ch)
            repositionTone(w)
        }
        return w.toString()
    }

    /** Куда ставить тон: сперва на ăâêôơ (в ươ — всегда на ơ!), затем на ư, иначе по правилам кластера гласных. */
    private fun tonePosition(w: CharSequence): Int {
        val cluster = vowelCluster(w) ?: return -1
        for (i in cluster) if (splitTone(w[i]).first in "ăâêôơ") return i
        for (i in cluster) if (splitTone(w[i]).first == 'ư') return i
        val size = cluster.last - cluster.first + 1
        val closed = cluster.last < w.length - 1
        return when {
            size == 1 -> cluster.first
            closed -> cluster.last
            size >= 3 -> cluster.first + 1
            else -> cluster.first
        }
    }
}
