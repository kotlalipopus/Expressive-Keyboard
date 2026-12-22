package com.expressive.keyboard

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

// ============================================================================
// ИИ-ПОМОЩНИК КЛАВИАТУРЫ (АНАЛОГ КУМО ДЛЯ НАСТРОЕК, ОФОРМЛЕНИЯ И ДИАГНОСТИКИ БАГОВ)
// Собирает компактный JSON-снимок без приватных данных и выполняет только
// безопасные tool calls из белого списка с полным откатом (Undo).
// ============================================================================

data class AssistantActionRecord(
    val summary: String,
    val prefKey: String? = null,
    val previousBool: Boolean? = null,
    val previousString: String? = null,
    val undoSnapshot: Map<String, Any?>? = null,
    val navigateTo: SettingsPage? = null
) {
    val canUndo: Boolean get() = prefKey != null || !undoSnapshot.isNullOrEmpty()
}

data class AssistantChatItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val actions: List<AssistantActionRecord> = emptyList(),
    val meta: String = ""
)

object KeyboardAssistant {

    private val ALLOWED_BOOL_PREFS = mapOf(
        "auto_correct_enabled" to "Автоисправление",
        "show_suggestions" to "Подсказки слов (Т9)",
        "emoji_suggestions" to "Подсказки эмодзи",
        "system_spellcheck" to "Системная проверка орфографии",
        "dict_auto_download" to "Автозагрузка словарей",
        "auto_capitalize" to "Заглавные буквы",
        "double_space_period" to "Точка двойным пробелом",
        "auto_space_punct" to "Пробел после знаков",
        "correct_everywhere" to "Исправлять во всех полях",
        "clipboard_history" to "История буфера обмена",
        "clip_screenshots" to "Скриншоты в буфере обмена",
        "clipboard_space_after_paste" to "Пробел после вставки из буфера",
        "clipboard_pinned_top" to "Закреплённые записи буфера сверху",
        "clipboard_hide_on_type" to "Скрывать буфер при наборе",
        "clipboard_quick_paste" to "Быстрая вставка из буфера",
        "glide_typing" to "Свайп-набор",
        "glide_trail" to "След свайпа",
        "backspace_swipe" to "Свайп по Backspace для удаления слов",
        "fast_backspace_repeat" to "Быстрое стирание удержанием",
        "ai_voice_cleanup" to "Чистая диктовка (ИИ)",
        "whisper_voice" to "Голосовой ввод Whisper",
        "haptics_enabled" to "Вибрация клавиш",
        "vibrate_on_release" to "Вибрация при отпускании",
        "strong_special_keys" to "Усиленная вибрация спецклавиш",
        "sound_enabled" to "Звук клавиш",
        "show_number_row" to "Ряд цифр",
        "show_key_borders" to "Контур клавиш",
        "key_background" to "Подложка клавиш",
        "liquid_glass" to "Жидкое стекло",
        "glass_merge" to "Слияние стеклянных клавиш",
        "dynamic_shadows" to "Динамические тени",
        "panel_animations" to "Анимации панелей",
        "show_header" to "Верхняя панель",
        "tools_button" to "Кнопка инструментов",
        "pinned_tools" to "Закреплённая панель инструментов",
        "edit_bar" to "Панель курсора и правок",
        "show_mic_button" to "Кнопка микрофона",
        "show_emoji_key" to "Кнопка эмодзи",
        "show_globe_key" to "Кнопка смены языка (глобус)",
        "show_hints" to "Подсказки доп. символов на клавишах",
        "key_preview" to "Всплывающая буква",
        "punctuation_keys" to "Запятая и точка у пробела",
        "swipe_up_hint" to "Свайп вверх для символов",
        "auto_pair" to "Парные скобки",
        "incognito" to "Режим инкогнито",
        "inline_calculator" to "Встроенный калькулятор",
        "smart_punctuation" to "Умная пунктуация",
        "dash_merge" to "Двойной дефис в тире",
        "dynamic_zones" to "Динамические зоны нажатий",
        "instant_input" to "Мгновенный ввод при касании",
        "swipe_down_hide" to "Свайп вниз скрывает клавиатуру",
        "floating_keyboard" to "Плавающая клавиатура",
        "number_pad" to "Цифровой блок",
        "emoji_return_keyboard" to "Возврат к буквам после эмодзи",
        "symbols_return_keyboard" to "Возврат к буквам после символа"
    )

    private val ALLOWED_CHOICE_PREFS: Map<String, Pair<String, Set<String>>> = mapOf(
        "ai_provider" to ("Провайдер ИИ" to setOf("AUTO", "CLOUD", "NANO", "GEMINI", "CLAUDE", "OPENAI", "GROQ", "OPENROUTER", "LANGUAGETOOL")),
        "auto_correct_strength" to ("Сила автоисправления" to setOf("SAFE", "NORMAL")),
        "theme_mode" to ("Режим темы" to setOf("SYSTEM", "LIGHT", "DARK")),
        "window_blur" to ("Размытие под клавиатурой" to setOf("THEME", "ON", "OFF")),
        "shape_amount" to ("Выразительные формы" to setOf("FULL", "ACCENTS", "NONE")),
        "sound_style" to ("Стиль звука" to setOf("SYSTEM", "SOFT", "BUBBLE", "WOOD", "MECHANICAL", "GLASS")),
        "space_long_action" to ("Удержание пробела" to setOf("PICKER", "AI_FIX", "VOICE", "EMOJI", "CLIPBOARD", "TOOLBAR", "SETTINGS", "OFF")),
        "space_swipe" to ("Свайп по пробелу" to setOf("OFF", "CURSOR", "LANG")),
        "space_swipe_vertical" to ("Вертикальный свайп по пробелу" to setOf("OFF", "CURSOR")),
        "one_handed" to ("Режим одной руки" to setOf("OFF", "LEFT", "RIGHT")),
        "clipboard_keep" to ("Хранение буфера обмена" to setOf("FOREVER", "DAY", "HOUR")),
        "clipboard_offer_position" to ("Подсказка буфера обмена" to setOf("ABOVE", "INLINE", "OFF")),
        "eco_when" to ("Энергосбережение" to setOf("SYSTEM", "ALWAYS", "NEVER")),
        "hold_mode" to ("Удержание клавиш" to setOf("VARIANTS", "POPUP")),
        "mic_action" to ("Действие кнопки микрофона" to setOf("VOICE", "AI_FIX", "EMOJI", "CLIPBOARD", "TRANSLATE", "GIF", "UNDO", "HIDE", "LANG", "OFF"))
    )

    private fun currentBoolValue(s: KeyboardSettings, key: String): Boolean? = when (key) {
        "auto_correct_enabled" -> s.autoCorrect
        "show_suggestions" -> s.showSuggestions
        "emoji_suggestions" -> s.emojiSuggestions
        "system_spellcheck" -> s.systemSpellcheck
        "dict_auto_download" -> s.dictAutoDownload
        "auto_capitalize" -> s.autoCapitalize
        "double_space_period" -> s.doubleSpacePeriod
        "auto_space_punct" -> s.autoSpacePunct
        "correct_everywhere" -> s.correctEverywhere
        "clipboard_history" -> s.clipboardHistory
        "clip_screenshots" -> s.clipScreenshots
        "clipboard_space_after_paste" -> s.clipboardSpaceAfterPaste
        "clipboard_pinned_top" -> s.clipboardPinnedTop
        "clipboard_hide_on_type" -> s.clipboardHideOnType
        "clipboard_quick_paste" -> s.clipboardQuickPaste
        "glide_typing" -> s.glideTyping
        "glide_trail" -> s.glideTrail
        "backspace_swipe" -> s.backspaceSwipe
        "fast_backspace_repeat" -> s.fastBackspaceRepeat
        "ai_voice_cleanup" -> s.aiVoiceCleanup
        "whisper_voice" -> s.whisperVoice
        "haptics_enabled" -> s.hapticsEnabled
        "vibrate_on_release" -> s.vibrateOnRelease
        "strong_special_keys" -> s.strongSpecialKeys
        "sound_enabled" -> s.soundEnabled
        "show_number_row" -> s.showNumberRow
        "show_key_borders" -> s.showKeyBorders
        "key_background" -> s.keyBackground
        "liquid_glass" -> s.liquidGlass
        "glass_merge" -> s.glassMerge
        "dynamic_shadows" -> s.dynamicShadows
        "panel_animations" -> s.panelAnimations
        "show_header" -> s.showHeader
        "tools_button" -> s.toolsButton
        "pinned_tools" -> s.pinnedTools
        "edit_bar" -> s.editBar
        "show_mic_button" -> s.showMicButton
        "show_emoji_key" -> s.showEmojiKey
        "show_globe_key" -> s.showGlobeKey
        "show_hints" -> s.showHints
        "key_preview" -> s.keyPreview
        "punctuation_keys" -> s.punctuationKeys
        "swipe_up_hint" -> s.swipeUpHint
        "auto_pair" -> s.autoPair
        "incognito" -> s.incognito
        "inline_calculator" -> s.inlineCalculator
        "smart_punctuation" -> s.smartPunctuation
        "dash_merge" -> s.dashMerge
        "dynamic_zones" -> s.dynamicZones
        "instant_input" -> s.instantInput
        "swipe_down_hide" -> s.swipeDownHide
        "floating_keyboard" -> s.floating
        "number_pad" -> s.numberPad
        "emoji_return_keyboard" -> s.emojiReturnToKeyboard
        "symbols_return_keyboard" -> s.symbolsReturnToKeyboard
        else -> null
    }

    private fun currentChoiceValue(s: KeyboardSettings, key: String): String? = when (key) {
        "ai_provider" -> s.aiProvider
        "auto_correct_strength" -> s.autoCorrectStrength
        "theme_mode" -> s.themeMode
        "window_blur" -> s.windowBlur
        "shape_amount" -> s.shapeAmount
        "sound_style" -> s.soundStyle
        "space_long_action" -> s.spaceLongAction
        "space_swipe" -> s.spaceSwipe
        "space_swipe_vertical" -> s.spaceSwipeVertical
        "one_handed" -> s.oneHanded
        "clipboard_keep" -> s.clipboardKeep
        "clipboard_offer_position" -> s.clipboardOfferPosition
        "eco_when" -> s.ecoWhen
        "hold_mode" -> s.holdMode
        "mic_action" -> s.micAction
        else -> null
    }

    private val VALID_FONTS = setOf("ROUNDED", "SYSTEM", "INTER", "GEIST", "TEKTUR", "MATRIX", "PIXEL", "SERIF", "MONO")

    /** Компактный JSON-снимок настроек и диагностики (строго без паролей, буфера, словаря и API-ключей). */
    fun buildDiagnostics(context: Context, s: KeyboardSettings): JSONObject = JSONObject().apply {
        put("appVersion", BuildConfig.VERSION_NAME)
        put("androidSdk", Build.VERSION.SDK_INT)
        put("device", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        put("imeEnabled", isImeEnabled(context))
        put("imeSelected", isImeSelected(context))
        put("micPermission", hasMicPermission(context))
        put("voiceActivityAvailable", VoiceBridge.available(context))
        put("languages", s.languages)
        put("themeMode", s.themeMode)
        put("designStyle", s.designStyle)
        put("skinPlugin", s.skinPlugin.ifBlank { "none" })
        put("colorSource", s.colorSource)
        put("shapePreset", s.shapePreset)
        put("shapeAmount", s.shapeAmount)
        put("fontStyle", s.fontStyle)
        put("cornerRadiusDp", s.cornerRadiusDp)
        put("keyHeightDp", s.keyHeightDp)
        put("showKeyBorders", s.showKeyBorders)
        put("liquidGlass", s.liquidGlass)
        put("windowBlur", s.windowBlur)
        put("aiProvider", s.aiProvider)
        put("hasByokKey", AiFix.hasByok(AiKeys.of(s)))
        put("aiVoiceCleanup", s.aiVoiceCleanup)
        put("whisperVoice", s.whisperVoice)
        put("autoCorrectEnabled", s.autoCorrect)
        put("autoCorrectStrength", s.autoCorrectStrength)
        put("showSuggestions", s.showSuggestions)
        put("emojiSuggestions", s.emojiSuggestions)
        put("systemSpellcheck", s.systemSpellcheck)
        put("dictAutoDownload", s.dictAutoDownload)
        put("clipboardHistory", s.clipboardHistory)
        put("clipScreenshots", s.clipScreenshots)
        put("clipboardOfferPosition", s.clipboardOfferPosition)
        put("clipboardKeep", s.clipboardKeep)
        put("showHeader", s.showHeader)
        put("toolsButton", s.toolsButton)
        put("pinnedTools", s.pinnedTools)
        put("toolbarHidden", s.toolbarHidden)
        put("showMicButton", s.showMicButton)
        put("micAction", s.micAction)
        put("hapticsEnabled", s.hapticsEnabled)
        put("soundEnabled", s.soundEnabled)
        put("soundStyle", s.soundStyle)
        put("glideTyping", s.glideTyping)
        put("dynamicZones", s.dynamicZones)
        put("instantInput", s.instantInput)
        put("numberRow", s.showNumberRow)
        put("punctuationKeys", s.punctuationKeys)
        put("floatingKeyboard", s.floating)
        put("oneHanded", s.oneHanded)
        put("ecoWhen", s.ecoWhen)
        put("incognito", s.incognito)
        put("hasProBalance", ExpressiveCloud.status.value.packCredits > 0)
    }

    /** Безопасные OpenAI-совместимые tool definitions для Worker. */
    fun toolDefinitions(): JSONArray = JSONArray().apply {
        put(
            JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", "style_keyboard")
                        .put(
                            "description",
                            "Actually customize and transform the keyboard's appearance: design theme, light/dark mode, accent color, expressive shapes, font, key roundness, borders, liquid glass, blur, height, number row, and sound. Use this whenever the user asks to make the keyboard pretty, stylish, dark, neon, glass, minimal, or change its look."
                        )
                        .put(
                            "parameters",
                            JSONObject()
                                .put("type", "object")
                                .put(
                                    "properties",
                                    JSONObject()
                                        .put(
                                            "design_style",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(DesignStyle.entries.map { it.id }))
                                                .put("description", "Overall visual theme: EXPRESSIVE (M3 Expressive cookies), MATERIAL (clean Google), GLASS (iOS Liquid Glass), CLASSIC, NEON, NEUMORPH, MINECRAFT, SAMSUNG, NOTHING")
                                        )
                                        .put(
                                            "theme_mode",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(listOf("SYSTEM", "LIGHT", "DARK")))
                                        )
                                        .put(
                                            "accent_color",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("description", "Hex color like '#7C4DFF', '#FF5252', '#00BFA5', '#2979FF', '#FF6D00', '#EC407A', or 'DYNAMIC' to match phone wallpaper")
                                        )
                                        .put(
                                            "shape_preset",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(ExpressiveShapePreset.entries.map { it.id }))
                                        )
                                        .put(
                                            "shape_amount",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(listOf("FULL", "ACCENTS", "NONE")))
                                        )
                                        .put(
                                            "font_style",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(VALID_FONTS.toList()))
                                        )
                                        .put(
                                            "corner_radius_dp",
                                            JSONObject()
                                                .put("type", "number")
                                                .put("description", "Key corner roundness from 6 (sharp) to 26 (very round/pill)")
                                        )
                                        .put("key_borders", JSONObject().put("type", "boolean"))
                                        .put("key_background", JSONObject().put("type", "boolean"))
                                        .put("liquid_glass", JSONObject().put("type", "boolean"))
                                        .put(
                                            "window_blur",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(listOf("THEME", "ON", "OFF")))
                                        )
                                        .put(
                                            "key_height_dp",
                                            JSONObject()
                                                .put("type", "number")
                                                .put("description", "Key height in dp from 44 (compact) to 62 (tall)")
                                        )
                                        .put("show_number_row", JSONObject().put("type", "boolean"))
                                        .put(
                                            "sound_style",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(listOf("SYSTEM", "SOFT", "BUBBLE", "WOOD", "MECHANICAL", "GLASS")))
                                        )
                                )
                        )
                )
        )
        put(
            JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", "set_boolean_setting")
                        .put("description", "Enable or disable a safe keyboard boolean setting.")
                        .put(
                            "parameters",
                            JSONObject()
                                .put("type", "object")
                                .put(
                                    "properties",
                                    JSONObject()
                                        .put(
                                            "key",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(ALLOWED_BOOL_PREFS.keys.toList()))
                                        )
                                        .put("value", JSONObject().put("type", "boolean"))
                                )
                                .put("required", JSONArray().put("key").put("value"))
                        )
                )
        )
        put(
            JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", "set_choice_setting")
                        .put("description", "Change a safe keyboard enum/choice setting.")
                        .put(
                            "parameters",
                            JSONObject()
                                .put("type", "object")
                                .put(
                                    "properties",
                                    JSONObject()
                                        .put(
                                            "key",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray(ALLOWED_CHOICE_PREFS.keys.toList()))
                                        )
                                        .put("value", JSONObject().put("type", "string"))
                                )
                                .put("required", JSONArray().put("key").put("value"))
                        )
                )
        )
        put(
            JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", "open_settings_page")
                        .put("description", "Offer a button to open a specific keyboard settings page.")
                        .put(
                            "parameters",
                            JSONObject()
                                .put("type", "object")
                                .put(
                                    "properties",
                                    JSONObject().put(
                                        "page",
                                        JSONObject()
                                            .put("type", "string")
                                            .put(
                                                "enum",
                                                JSONArray(
                                                    listOf(
                                                        "THEMES", "COLORS", "FONT", "BUTTON_SHAPES", "SIZE",
                                                        "KEYS", "LAYOUT", "LANGUAGES", "TYPING", "GESTURES",
                                                        "CLIPBOARD", "FEEDBACK", "POWER", "PLUGINS", "BACKUP", "SUPPORTER"
                                                    )
                                                )
                                            )
                                    )
                                )
                                .put("required", JSONArray().put("page"))
                        )
                )
        )
        put(
            JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", "fix_keyboard_bug")
                        .put("description", "Apply a safe built-in recovery fix for common keyboard bugs: clipboard (disables incognito, enables clipboard_history/header/toolbar), suggestions (fixes T9/autocorrect/incognito), lag/stutter, voice dictation, broken custom layout, or broken skin.")
                        .put(
                            "parameters",
                            JSONObject()
                                .put("type", "object")
                                .put(
                                    "properties",
                                    JSONObject().put(
                                        "preset",
                                        JSONObject()
                                            .put("type", "string")
                                            .put("enum", JSONArray(listOf("clipboard", "suggestions", "lag", "voice", "layout", "skin")))
                                    )
                                )
                                .put("required", JSONArray().put("preset"))
                        )
                )
        )
    }

    private fun parseHexColor(raw: String): Int? {
        val clean = raw.trim().removePrefix("#")
        return when (clean.length) {
            6 -> clean.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }
            8 -> clean.toLongOrNull(16)?.toInt()
            else -> null
        }
    }

    private fun snapshotKeys(prefs: android.content.SharedPreferences, keys: Collection<String>): Map<String, Any?> {
        val all = prefs.all
        return buildMap {
            for (k in keys) put(k, all[k])
        }
    }

    fun executeTool(context: Context, call: CloudToolCall): Pair<String, AssistantActionRecord?> {
        val args = runCatching { JSONObject(call.argumentsJson) }.getOrDefault(JSONObject())
        val prefs = KeyboardPrefs.prefs(context)
        return when (call.name) {
            "style_keyboard" -> {
                val styleKeys = listOf(
                    "design_style", "skin_plugin", "accent_shape_preset", "wave_count", "wave_amplitude_percent",
                    "corner_radius_dp", "corner_radius_user", "font_style", "font_style_user",
                    "color_background", "color_key", "color_key_text", "color_func", "color_func_text",
                    "theme_mode", "color_source", "seed_color", "color_accent", "shape_amount",
                    "show_key_borders", "key_background", "liquid_glass", "window_blur",
                    "key_height_dp", "show_number_row", "sound_style", "sound_enabled"
                )
                val snap = snapshotKeys(prefs, styleKeys)
                val changes = mutableListOf<String>()

                val designId = args.optString("design_style", "").trim().uppercase()
                if (designId.isNotEmpty()) {
                    val style = DesignStyle.entries.firstOrNull { it.id == designId }
                    if (style != null) {
                        style.apply(context)
                        changes += style.title
                    }
                }

                KeyboardPrefs.edit(context) {
                    val themeMode = args.optString("theme_mode", "").trim().uppercase()
                    if (themeMode in setOf("SYSTEM", "LIGHT", "DARK")) {
                        putString("theme_mode", themeMode)
                        changes += when (themeMode) {
                            "DARK" -> tr("тёмная тема")
                            "LIGHT" -> tr("светлая тема")
                            else -> tr("системная тема")
                        }
                    }

                    val accentRaw = args.optString("accent_color", "").trim()
                    if (accentRaw.equals("DYNAMIC", ignoreCase = true)) {
                        putString("color_source", "DYNAMIC")
                        putInt("color_accent", 0)
                        changes += tr("цвета обоев")
                    } else if (accentRaw.isNotEmpty()) {
                        parseHexColor(accentRaw)?.let { argb ->
                            putString("color_source", "SEED")
                            putInt("seed_color", argb)
                            putInt("color_accent", argb)
                            changes += tr("акцент {0}", accentRaw.uppercase())
                        }
                    }

                    val shapeRaw = args.optString("shape_preset", "").trim().uppercase()
                    if (shapeRaw.isNotEmpty()) {
                        val preset = ExpressiveShapePreset.entries.firstOrNull {
                            it.id.equals(shapeRaw, true) || it.name.equals(shapeRaw, true)
                        }
                        if (preset != null) {
                            putString("accent_shape_preset", preset.id)
                            putInt("wave_count", preset.defaultWaves)
                            putFloat("wave_amplitude_percent", preset.defaultAmplitude)
                            changes += tr(preset.title)
                        }
                    }

                    val shapeAmt = args.optString("shape_amount", "").trim().uppercase()
                    if (shapeAmt in setOf("FULL", "ACCENTS", "NONE")) {
                        putString("shape_amount", shapeAmt)
                    }

                    val font = args.optString("font_style", "").trim().uppercase()
                    if (font in VALID_FONTS) {
                        putString("font_style", font)
                        putBoolean("font_style_user", true)
                        changes += tr("шрифт {0}", font)
                    }

                    if (args.has("corner_radius_dp")) {
                        val r = args.optDouble("corner_radius_dp", Double.NaN)
                        if (!r.isNaN()) {
                            putFloat("corner_radius_dp", r.toFloat().coerceIn(0f, 30f))
                            putBoolean("corner_radius_user", true)
                            changes += tr("скругление {0}dp", r.toInt().coerceIn(6, 26))
                        }
                    }

                    if (args.has("key_borders")) {
                        val b = args.optBoolean("key_borders")
                        putBoolean("show_key_borders", b)
                        changes += if (b) tr("контуры клавиш") else tr("без контуров")
                    }
                    if (args.has("key_background")) {
                        putBoolean("key_background", args.optBoolean("key_background"))
                    }
                    if (args.has("liquid_glass")) {
                        val lg = args.optBoolean("liquid_glass")
                        putBoolean("liquid_glass", lg)
                        if (lg) changes += "Liquid Glass"
                    }

                    val blur = args.optString("window_blur", "").trim().uppercase()
                    if (blur in setOf("THEME", "ON", "OFF")) {
                        putString("window_blur", blur)
                        if (blur == "ON") changes += tr("размытие фона")
                    }

                    if (args.has("key_height_dp")) {
                        val h = args.optDouble("key_height_dp", Double.NaN)
                        if (!h.isNaN()) {
                            putFloat("key_height_dp", h.toFloat().coerceIn(32f, 92f))
                        }
                    }

                    if (args.has("show_number_row")) {
                        val nr = args.optBoolean("show_number_row")
                        putBoolean("show_number_row", nr)
                        if (nr) changes += tr("ряд цифр")
                    }

                    val sound = args.optString("sound_style", "").trim().uppercase()
                    if (sound in setOf("SYSTEM", "SOFT", "BUBBLE", "WOOD", "MECHANICAL", "GLASS")) {
                        putString("sound_style", sound)
                        putBoolean("sound_enabled", true)
                        changes += tr("звук {0}", sound)
                    }
                }

                if (changes.isEmpty()) {
                    return "Error: style_keyboard called with no recognized style fields." to null
                }
                val summary = tr("Оформление: {0}", changes.distinct().take(4).joinToString(" · "))
                "OK: applied keyboard style (${changes.joinToString(", ")})." to AssistantActionRecord(
                    summary = summary,
                    undoSnapshot = snap
                )
            }
            "set_boolean_setting" -> {
                val rawKey = args.optString("key", "").trim().lowercase()
                val key = when (rawKey) {
                    "auto_correct", "autocorrect" -> "auto_correct_enabled"
                    "suggestions", "t9", "word_suggestions" -> "show_suggestions"
                    "spellcheck", "spell_check" -> "system_spellcheck"
                    "clipboard", "enable_clipboard", "clipboard_enabled" -> "clipboard_history"
                    "screenshots", "clipboard_screenshots" -> "clip_screenshots"
                    "haptic_feedback", "haptics", "vibration" -> "haptics_enabled"
                    "sound_on_key", "sound", "key_sound" -> "sound_enabled"
                    "number_row", "numbers_row" -> "show_number_row"
                    "key_borders", "borders" -> "show_key_borders"
                    "header", "top_bar", "toolbar" -> "show_header"
                    "mic", "microphone", "mic_button" -> "show_mic_button"
                    "emoji_key", "emoji_button" -> "show_emoji_key"
                    "globe_key", "globe_button" -> "show_globe_key"
                    "private_mode", "incognito_mode" -> "incognito"
                    else -> rawKey
                }
                val label = ALLOWED_BOOL_PREFS[key]
                    ?: return "Error: setting '$rawKey' does not exist in allowed boolean settings. Allowed keys: ${ALLOWED_BOOL_PREFS.keys.joinToString()}." to null
                val value = args.optBoolean("value", false)
                val curSettings = KeyboardPrefs.current(context)
                val prev = currentBoolValue(curSettings, key) ?: runCatching { prefs.getBoolean(key, false) }.getOrDefault(false)
                if (prev == value) {
                    return "NO_CHANGE: '$key' is ALREADY $value (nothing changed). Check diagnostics JSON for OTHER blocking settings (for example, incognito=true blocks clipboard and suggestions, or showHeader=false hides top bar)." to null
                }
                KeyboardPrefs.edit(context) { putBoolean(key, value) }
                val stateText = if (value) tr("включено") else tr("выключено")
                val rec = AssistantActionRecord(
                    summary = "${tr(label)}: $stateText",
                    prefKey = key,
                    previousBool = prev
                )
                "OK: $key changed from $prev to $value" to rec
            }
            "set_choice_setting" -> {
                val key = args.optString("key", "").trim().lowercase()
                val spec = ALLOWED_CHOICE_PREFS[key]
                    ?: return "Error: setting '$key' does not exist in allowed choice settings. Allowed keys: ${ALLOWED_CHOICE_PREFS.keys.joinToString()}." to null
                val value = args.optString("value", "").trim().uppercase()
                if (value !in spec.second) {
                    return "Error: invalid value '$value' for $key. Allowed: ${spec.second.joinToString()}" to null
                }
                val curSettings = KeyboardPrefs.current(context)
                val prev = currentChoiceValue(curSettings, key) ?: runCatching { prefs.getString(key, "") ?: "" }.getOrDefault("")
                if (prev.equals(value, ignoreCase = true)) {
                    return "NO_CHANGE: '$key' is ALREADY $value (nothing changed)." to null
                }
                val snap = if (key == "space_long_action") snapshotKeys(prefs, listOf("space_long_action", "space_long_press")) else null
                KeyboardPrefs.edit(context) {
                    putString(key, value)
                    if (key == "space_long_action") {
                        putBoolean("space_long_press", value != "OFF")
                    }
                }
                val rec = if (snap != null) {
                    AssistantActionRecord(summary = "${tr(spec.first)} → $value", undoSnapshot = snap)
                } else {
                    AssistantActionRecord(summary = "${tr(spec.first)} → $value", prefKey = key, previousString = prev)
                }
                "OK: $key changed from $prev to $value" to rec
            }
            "open_settings_page" -> {
                val pageName = args.optString("page", "").uppercase()
                val page = SettingsPage.entries.firstOrNull { it.name == pageName }
                    ?: return "Error: unknown page '$pageName'" to null
                val rec = AssistantActionRecord(
                    summary = tr("Открыть раздел «{0}»", tr(page.title)),
                    navigateTo = page
                )
                "OK: suggested opening ${page.name}" to rec
            }
            "fix_keyboard_bug" -> {
                val cur = KeyboardPrefs.current(context)
                when (args.optString("preset", "").lowercase()) {
                    "clipboard" -> {
                        val snap = snapshotKeys(prefs, listOf("incognito", "clipboard_history", "show_header", "toolbar_hidden"))
                        val fixed = mutableListOf<String>()
                        val hiddenList = cur.toolbarHidden.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                        val clipHidden = "clipboard" in hiddenList
                        KeyboardPrefs.edit(context) {
                            if (cur.incognito) {
                                putBoolean("incognito", false)
                                fixed += tr("выключен режим инкогнито")
                            }
                            if (!cur.clipboardHistory) {
                                putBoolean("clipboard_history", true)
                                fixed += tr("включена история буфера обмена")
                            }
                            if (!cur.showHeader) {
                                putBoolean("show_header", true)
                                fixed += tr("включена верхняя панель")
                            }
                            if (clipHidden) {
                                putString("toolbar_hidden", hiddenList.filterNot { it == "clipboard" }.joinToString(","))
                                fixed += tr("возвращена кнопка буфера в панель")
                            }
                        }
                        if (fixed.isEmpty()) {
                            "NO_CHANGE: clipboard_history=true, incognito=false, show_header=true, and toolbar clipboard button are all already enabled. Explain to user that settings are fine and Android restricts background clipboard reading when keyboard is closed." to null
                        } else {
                            "OK: fixed clipboard issues: ${fixed.joinToString(", ")}." to AssistantActionRecord(
                                summary = tr("Буфер обмена: {0}", fixed.joinToString(" · ")),
                                undoSnapshot = snap
                            )
                        }
                    }
                    "suggestions" -> {
                        val snap = snapshotKeys(prefs, listOf("incognito", "show_suggestions", "auto_correct_enabled", "dict_auto_download", "show_header"))
                        val fixed = mutableListOf<String>()
                        KeyboardPrefs.edit(context) {
                            if (cur.incognito) {
                                putBoolean("incognito", false)
                                fixed += tr("выключен режим инкогнито")
                            }
                            if (!cur.showSuggestions) {
                                putBoolean("show_suggestions", true)
                                fixed += tr("включены подсказки слов")
                            }
                            if (!cur.autoCorrect) {
                                putBoolean("auto_correct_enabled", true)
                                fixed += tr("включено автоисправление")
                            }
                            if (!cur.dictAutoDownload) {
                                putBoolean("dict_auto_download", true)
                                fixed += tr("включена автозагрузка словарей")
                            }
                            if (!cur.showHeader) {
                                putBoolean("show_header", true)
                                fixed += tr("включена верхняя панель")
                            }
                        }
                        if (fixed.isEmpty()) {
                            "NO_CHANGE: suggestions, autocorrect, dictionaries, header are already enabled and incognito is off." to null
                        } else {
                            "OK: fixed suggestions/T9: ${fixed.joinToString(", ")}." to AssistantActionRecord(
                                summary = tr("Подсказки и Т9: {0}", fixed.joinToString(" · ")),
                                undoSnapshot = snap
                            )
                        }
                    }
                    "lag" -> {
                        val snap = snapshotKeys(prefs, listOf("instant_input", "window_blur", "dynamic_shadows", "liquid_glass"))
                        KeyboardPrefs.edit(context) {
                            putBoolean("instant_input", true)
                            putString("window_blur", "OFF")
                            putBoolean("dynamic_shadows", false)
                            putBoolean("liquid_glass", false)
                        }
                        "OK: enabled instant_input and disabled heavy blur/shadows/glass to fix keyboard lag." to AssistantActionRecord(
                            summary = tr("Исправление лагов: ускорен отклик, выключены тяжёлые эффекты"),
                            undoSnapshot = snap
                        )
                    }
                    "voice" -> {
                        val snap = snapshotKeys(prefs, listOf("ai_voice_cleanup", "ai_provider"))
                        KeyboardPrefs.edit(context) {
                            putBoolean("ai_voice_cleanup", true)
                            putString("ai_provider", "AUTO")
                        }
                        val micOk = hasMicPermission(context)
                        val info = if (micOk) "Mic permission OK." else "Mic permission is MISSING — ask user to grant RECORD_AUDIO."
                        "OK: enabled ai_voice_cleanup and set ai_provider=AUTO. $info" to AssistantActionRecord(
                            summary = tr("Голосовой ввод: включена чистая диктовка и Expressive Cloud"),
                            undoSnapshot = snap
                        )
                    }
                    "layout" -> {
                        val snap = snapshotKeys(prefs, listOf("user_layouts", "key_variants", "lang_layouts"))
                        KeyboardPrefs.edit(context) {
                            remove("user_layouts")
                            remove("key_variants")
                            remove("lang_layouts")
                        }
                        "OK: reset custom key layout and long-press overrides to defaults." to AssistantActionRecord(
                            summary = tr("Сброшены сломанные перестановки клавиш"),
                            undoSnapshot = snap
                        )
                    }
                    "skin" -> {
                        val snap = snapshotKeys(prefs, listOf("skin_plugin", "design_style"))
                        DesignStyle.EXPRESSIVE.apply(context)
                        "OK: reset active skin plugin to default Material 3 Expressive theme." to AssistantActionRecord(
                            summary = tr("Сброшен проблемный скин на Material 3 Expressive"),
                            undoSnapshot = snap
                        )
                    }
                    else -> "Error: unknown bug-fix preset" to null
                }
            }
            else -> "Error: unknown tool '${call.name}'" to null
        }
    }

    fun undoAction(context: Context, action: AssistantActionRecord) {
        val snap = action.undoSnapshot
        if (!snap.isNullOrEmpty()) {
            KeyboardPrefs.edit(context) {
                for ((k, v) in snap) {
                    when (v) {
                        null -> remove(k)
                        is Boolean -> putBoolean(k, v)
                        is String -> putString(k, v)
                        is Int -> putInt(k, v)
                        is Float -> putFloat(k, v)
                        is Long -> putLong(k, v)
                    }
                }
            }
            return
        }
        val key = action.prefKey ?: return
        KeyboardPrefs.edit(context) {
            if (action.previousBool != null) putBoolean(key, action.previousBool)
            else if (action.previousString != null) putString(key, action.previousString)
        }
    }
}
