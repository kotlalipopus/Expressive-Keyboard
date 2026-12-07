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
            Icons.Rounded.Style,
            "Обновлённые темы и автосинхронизация",
            "Переработаны Liquid Glass, Nothing, Неон, Неоморфизм, Классика и Samsung One UI; добавлены шрифты Inter, Geist, Tektur и Matrix, минималистичные превью без букв и автообновление изменённых настроек темы.",
            onClick = { onNavigate(SettingsPage.THEMES) }
        )
        ActionItem(
            Icons.Rounded.Apps,
            "Новая иконка приложения",
            "Чёрно-белая адаптивная иконка, аккуратно вписанная в круг, и выбор между «Новой» и «Старой» в настройках приложения.",
            onClick = { onNavigate(SettingsPage.ABOUT) }
        )
        ActionItem(
            Icons.Rounded.RoundedCorner,
            "Скруглённые верхние углы без шапки",
            "Верхние два края клавиатуры остаются скруглёнными даже при выключенной верхней панели (можно переключить в «Клавишах и кнопках»).",
            onClick = { onNavigate(SettingsPage.KEYS) }
        )
        ActionItem(
            Icons.Rounded.Search,
            "Умный поиск сразу показывает опцию",
            "При выборе результата поиска нужный раздел плавно прокручивается к самой опции и подсвечивает её.",
            onClick = { onNavigate(SettingsPage.HOME) }
        )
        ActionItem(
            Icons.Rounded.EmojiEmotions,
            "Подсказки эмодзи и новые раскладки",
            "Подсказки подходящих эмодзи по набранному слову, фонетический бенгальский (Avro), урду (Индия), исправление RTL-символов в персидском и точнее свайп-набор.",
            onClick = { onNavigate(SettingsPage.TYPING) }
        )
        ActionItem(
            Icons.Rounded.Spellcheck,
            "Исправлено красное подчёркивание слов",
            "Расширены подтипы ввода и языковые теги для системной проверки правописания, чтобы слова на выбранном языке не помечались ошибочными.",
            onClick = { onNavigate(SettingsPage.LANGUAGES) }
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
