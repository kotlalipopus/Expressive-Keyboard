package com.expressive.keyboard

import android.content.ComponentName
import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype

// ============================================================================
// ПОДТИПЫ ВВОДА ПО ЯЗЫКАМ
// Проверка правописания в приложениях (красные подчёркивания) берёт язык из текущего подтипа клавиатуры.
// Был английский подтип, а печатали по-русски — всё русское помечалось ошибкой. Теперь у каждого
// включённого языка свой подтип (основные объявлены статически в method.xml с languageTag, остальные
// регистрируются динамически), и при показе клавиатуры и смене языка подтип всегда сверяется с системой.
// ============================================================================

object Subtypes {
    private const val EXTRA = "lang="
    /** Подтипы, статически объявленные в method.xml: для них дополнительные не нужны. */
    private val DECLARED = setOf(
        "ru_RU", "en_US", "en_GB", "uk_UA", "be_BY", "kk_KZ",
        "de_DE", "fr_FR", "es_ES", "it_IT", "pt_BR", "pl_PL",
        "tr_TR", "nl_NL", "cs_CZ", "ar_EG", "he_IL", "id_ID",
        "vi_VN", "ko_KR", "ja_JP", "zh_CN"
    )

    @Volatile private var registeredFor: String? = null
    @Volatile private var info: InputMethodInfo? = null
    /** Подтип, на который клавиатура переключилась сама: его ответный вызов не меняет язык. */
    @Volatile private var lastSwitched: InputMethodSubtype? = null
    @Volatile private var lastSwitchedAt: Long = 0L
    @Volatile private var lastSyncedLangId: String? = null
    @Volatile private var lastAttemptLangId: String? = null
    @Volatile private var lastAttemptAt: Long = 0L

    private fun imm(context: Context) = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    private fun imeId(context: Context) = ComponentName(context, ComposeKeyboardService::class.java).flattenToShortString()

    /** "ru-RU" → "ru_RU": так локаль записывается в подтипах. */
    private fun localeOf(lang: KeyboardLanguage) = lang.locale.replace('-', '_')

    private fun tagOf(subtype: InputMethodSubtype): String =
        subtype.languageTag.ifBlank { subtype.locale.replace('_', '-') }

    private fun baseOf(localeOrTag: String): String =
        localeOrTag.replace('-', '_').substringBefore('_').lowercase()

    private fun sameLocale(a: InputMethodSubtype?, b: InputMethodSubtype?): Boolean {
        if (a == null || b == null) return false
        if (a == b) return true
        val exA = a.extraValue.orEmpty()
        val exB = b.extraValue.orEmpty()
        if (exA.startsWith(EXTRA) || exB.startsWith(EXTRA)) {
            if (exA != exB) return false
        }
        val tagA = tagOf(a).replace('_', '-')
        val tagB = tagOf(b).replace('_', '-')
        return tagA.equals(tagB, ignoreCase = true)
    }

    private fun build(lang: KeyboardLanguage): InputMethodSubtype {
        val b = InputMethodSubtype.InputMethodSubtypeBuilder()
            .setSubtypeLocale(localeOf(lang))
            .setLanguageTag(lang.locale)
            .setSubtypeMode("keyboard")
            .setSubtypeExtraValue(EXTRA + lang.id)
            .setIsAuxiliary(false)
            .setIsAsciiCapable(lang.rows.flatten().any { s -> s.any { it in 'a'..'z' } })
            .setSubtypeId(("subtype:" + lang.id).hashCode())
        if (Build.VERSION.SDK_INT >= 34) b.setSubtypeNameOverride(lang.displayTitle())
        return b.build()
    }

    /**
     * Свои подтипы для включённых языков вне DECLARED.
     * Всегда проверяем реальный список подтипов системы: после обновления приложения Android может
     * сбросить дополнительные подтипы, даже если SharedPreferences сохранились.
     */
    fun register(context: Context, languages: List<KeyboardLanguage>) {
        val extra = languages.filter { it.locale.isNotBlank() && localeOf(it) !in DECLARED }
        val signature = extra.joinToString(",") { it.id + "/" + it.locale }
        runCatching {
            val currentInfo = ownInfo(context, forceRefresh = signature != registeredFor)
            val existingExtras = currentInfo?.let(::subtypes)
                ?.mapNotNull { it.extraValue?.takeIf { e -> e.startsWith(EXTRA) } }
                ?.toSet()
                .orEmpty()
            val expectedExtras = extra.map { EXTRA + it.id }.toSet()
            val needsUpdate = existingExtras != expectedExtras
            if (needsUpdate) {
                @Suppress("DEPRECATION")
                imm(context)?.setAdditionalInputMethodSubtypes(imeId(context), extra.map(::build).toTypedArray())
                context.getSharedPreferences(WordPredictorEngine.DATA_PREFS, Context.MODE_PRIVATE)
                    .edit().putString("subtypes", signature).apply()
                info = null
            }
            registeredFor = signature
        }
    }

    private fun ownInfo(context: Context, forceRefresh: Boolean = false): InputMethodInfo? {
        if (!forceRefresh) info?.let { return it }
        val id = imeId(context)
        return runCatching { imm(context)?.inputMethodList?.firstOrNull { it.id == id } }
            .getOrNull()
            ?.also { info = it }
    }

    private fun subtypes(i: InputMethodInfo): List<InputMethodSubtype> = (0 until i.subtypeCount).map { i.getSubtypeAt(it) }

    /** Подтип языка: свой (по коду языка), точная локаль/languageTag, затем общий базовый язык. */
    private fun findIn(all: List<InputMethodSubtype>, lang: KeyboardLanguage): InputMethodSubtype? {
        val loc = localeOf(lang)
        val base = baseOf(lang.locale)
        return all.firstOrNull { it.extraValue == EXTRA + lang.id }
            ?: all.firstOrNull { it.languageTag.equals(lang.locale, ignoreCase = true) }
            ?: all.firstOrNull { it.locale.equals(loc, ignoreCase = true) }
            ?: all.firstOrNull { baseOf(tagOf(it)) == base }
    }

    private fun subtypeFor(context: Context, lang: KeyboardLanguage): InputMethodSubtype? {
        val cached = ownInfo(context)?.let { findIn(subtypes(it), lang) }
        if (cached != null) return cached
        // Если подтип только что добавлен через setAdditionalInputMethodSubtypes — перечитываем свежий список
        return ownInfo(context, forceRefresh = true)?.let { findIn(subtypes(it), lang) }
    }

    /** Язык подтипа из списка включённых; null — подтип не наш или язык выключен. */
    fun languageOf(subtype: InputMethodSubtype?, enabled: List<KeyboardLanguage>, current: KeyboardLanguage): KeyboardLanguage? {
        subtype ?: return null
        val extra = subtype.extraValue.orEmpty()
        if (extra.startsWith(EXTRA)) {
            val id = extra.removePrefix(EXTRA)
            return enabled.firstOrNull { it.id == id }
        }
        val tag = tagOf(subtype)
        if (tag.isBlank()) return null
        val loc = tag.replace('-', '_')
        if (localeOf(current).equals(loc, ignoreCase = true)) return current
        val exact = enabled.firstOrNull { localeOf(it).equals(loc, ignoreCase = true) }
        if (exact != null) return exact
        // если точного совпадения среди включённых нет (например, у пользователя только en_GB, а система дала en_US),
        // маппим по базовому языку, только если это не тот же базовый язык, что уже активен
        val byBase = enabled.filter { baseOf(it.locale) == baseOf(loc) }
        return if (byBase.size == 1 && byBase[0] != current) byBase[0] else null
    }

    /** Это ответ на наше собственное переключение. */
    fun isOwnSwitch(subtype: InputMethodSubtype?): Boolean {
        val last = lastSwitched ?: return false
        if (sameLocale(subtype, last)) return true
        // Защита от гонки и отката на старый подтип (HyperOS/OneUI/AOSP): сразу после нашего switchInputMethod
        // система может прислать промежуточный или прежний подтип — игнорируем, чтобы язык не сбрасывался обратно
        return SystemClock.uptimeMillis() - lastSwitchedAt < 600L
    }

    /**
     * Переключить подтип под язык клавиатуры (без смены самой клавиатуры).
     * При force = false (авто-сверка в onStartInputView) защищаемся от повторных вызовов
     * switchInputMethod — на ряде прошивок лишний switchInputMethod перезапускает окно клавиатуры
     * при каждом фокусе поля (OTP-коды, повторные нажатия в Telegram и т.п.).
     */
    fun switchTo(service: InputMethodService, lang: KeyboardLanguage, force: Boolean = true): Boolean = runCatching {
        val now = SystemClock.uptimeMillis()
        if (!force) {
            if (lastSyncedLangId == lang.id) return@runCatching true
            if (lastAttemptLangId == lang.id && now - lastAttemptAt < 4000L) return@runCatching true
        }
        val i = ownInfo(service) ?: return@runCatching false
        val target = subtypeFor(service, lang) ?: return@runCatching false
        val actual = imm(service)?.currentInputMethodSubtype
        if (!force && actual == null) {
            // Во время быстрого переключения фокуса IMMS может временно вернуть null — не перезапускаем IME!
            return@runCatching true
        }
        if (sameLocale(actual, target)) {
            lastSwitched = actual ?: target
            lastSyncedLangId = lang.id
            return@runCatching true
        }
        // На ряде OEM-прошивок (MIUI/HyperOS, OneUI, ColorOS) системный подтип может быть
        // ru вместо ru_RU или en_US вместо en_GB — при авто-сверке (force = false) не дёргаем
        // switchInputMethod, если базовый язык уже совпадает, иначе система закрывает окно IME!
        if (!force && actual != null && baseOf(tagOf(actual)) == baseOf(lang.locale)) {
            lastSwitched = actual
            lastSyncedLangId = lang.id
            return@runCatching true
        }
        lastSwitched = target
        lastSwitchedAt = now
        lastSyncedLangId = lang.id
        lastAttemptLangId = lang.id
        lastAttemptAt = now
        if (Build.VERSION.SDK_INT >= 28) {
            service.switchInputMethod(i.id, target)
        } else {
            val token = service.window?.window?.attributes?.token ?: return@runCatching false
            @Suppress("DEPRECATION")
            imm(service)?.setInputMethodAndSubtype(token, i.id, target)
        }
        true
    }.getOrDefault(false)

    /** Подтип сменили извне (системная кнопка, выбор клавиатуры): запомнить, чтобы не переключать обратно зря. */
    fun noteCurrent(subtype: InputMethodSubtype?) {
        lastSwitched = subtype
        lastSyncedLangId = null
    }
}
