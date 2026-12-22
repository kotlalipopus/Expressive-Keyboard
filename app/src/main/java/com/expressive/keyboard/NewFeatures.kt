package com.expressive.keyboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlin.math.roundToInt

// Страницы «Новое» и «Энергосбережение».

/** Размер клавиатуры в альбомной: и в «Клавишах», и в «Новом». */
@Composable
internal fun LandscapeScaleItem(settings: KeyboardSettings) {
    val context = LocalContext.current
    SliderItem(
        icon = Icons.Rounded.ScreenRotation, title = "Размер клавиатуры в альбомной",
        value = settings.landscapeScale, range = 0.7f..1.8f,
        format = { "${(it * 100).roundToInt()}%" },
        onCommit = { v -> KeyboardPrefs.edit(context) { putFloat("landscape_scale", v) } }
    )
}

@Composable
internal fun WhatsNewPage(onNavigate: (SettingsPage) -> Unit) {
    InfoCard(Icons.Rounded.NewReleases, tr("В версии {0}", BuildConfig.VERSION_NAME.substringBefore('-')))
    SettingsSection("В этом обновлении") {
        ActionItem(
            Icons.Rounded.AutoAwesome,
            "Живой Кумо и мгновенная правка текста",
            "Интерактивный маскот Кумо с меню по удержанию (выбор Pro-модели и Whisper), кнопка «Кумо: Исправить текст» в панели функций, на верхней кнопке и на удержании пробела и языка.",
            onClick = { onNavigate(SettingsPage.KEYS) }
        )
        ActionItem(
            Icons.Rounded.GraphicEq,
            "Облачный Whisper и умная очистка речи",
            "Точная диктовка Whisper с автостопом по тишине и живой пиксельной волной прямо в верхней строке — убирает оговорки и расставляет знаки препинания.",
            onClick = { onNavigate(SettingsPage.TYPING) }
        )
        ActionItem(
            Icons.Rounded.Favorite,
            "Раздел «Поддержать» и облачный бэкап",
            "Вход через Telegram, несгораемый Pro-баланс с выбором моделей (DeepSeek, Qwen, Gemma, GPT-OSS), облачное сохранение настроек и закрытый канал.",
            onClick = { onNavigate(SettingsPage.SUPPORTER) }
        )
        ActionItem(
            Icons.Rounded.RoundedCorner,
            "Скругление отдельных клавиш, монохром и шрифт приложения",
            "Отдельное скругление для пробела, Backspace, Shift и Enter, минимум скругления от 0 dp, чистая чёрно-белая палитра (#000000) и настройка «Менять шрифт в приложении».",
            onClick = { onNavigate(SettingsPage.SIZE) }
        )
        ActionItem(
            Icons.Rounded.Bolt,
            "Живой свайп, возврат с ?123 и ускорение",
            "Живой предпросмотр одного слова при свайпе, автовозврат к буквам с ?123 по пробелу и отправке после ввода символа, снижение расхода ОЗУ и плавная работа в Telegram и Chrome.",
            onClick = { onNavigate(SettingsPage.TYPING) }
        )
    }
}

@Composable
private fun EcoWhenItem(settings: KeyboardSettings) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { PowerState.update(context) }
    val on = when (settings.ecoWhen) {
        "ALWAYS" -> true
        "NEVER" -> false
        else -> PowerState.saver
    }
    ChoiceItem(
        Icons.Rounded.BatterySaver, "Когда включать", if (on) "Сейчас включено" else "Сейчас выключено",
        listOf("SYSTEM" to "Вместе с системой", "ALWAYS" to "Всегда", "NEVER" to "Никогда"), settings.ecoWhen
    ) { v -> KeyboardPrefs.edit(context) { putString("eco_when", v) } }
}

@Composable
internal fun PowerPage(settings: KeyboardSettings) {
    val context = LocalContext.current
    fun set(key: String, v: Boolean) = KeyboardPrefs.edit(context) { putBoolean(key, v) }
    SettingsSection(null) { EcoWhenItem(settings) }
    SettingsSection("Что выключается") {
        ToggleItem(Icons.Rounded.BlurOn, "Размытие и жидкое стекло", "Заметнее всего на заряде: размытие приложения и линзы на клавишах", settings.ecoBlur) { set("eco_blur", it) }
        ToggleItem(Icons.Rounded.Animation, "Анимация нажатия клавиш", null, settings.ecoPress) { set("eco_press", it) }
        ToggleItem(Icons.Rounded.Animation, "Анимация панелей", null, settings.ecoPanels) { set("eco_panels", it) }
        ToggleItem(Icons.Rounded.Gesture, "След при свайп-наборе", null, settings.ecoTrail) { set("eco_trail", it) }
        ToggleItem(Icons.Rounded.TouchApp, "Всплывающая буква при нажатии", null, settings.ecoPreview) { set("eco_preview", it) }
        ToggleItem(Icons.Rounded.Vibration, "Вибрация", null, settings.ecoHaptics) { set("eco_haptics", it) }
        ToggleItem(Icons.Rounded.VolumeUp, "Звук нажатия клавиш", null, settings.ecoSound) { set("eco_sound", it) }
        ToggleItem(Icons.Rounded.Spellcheck, "Подсказки слов", null, settings.ecoSuggestions) { set("eco_suggestions", it) }
    }
}
