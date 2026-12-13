package com.expressive.keyboard

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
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
            Icons.Rounded.Palette,
            "Полноценная студия тем",
            "Настоящая живая клавиатура в редакторе, слои клавиш, умный генератор палитры из фото, переменные \$var, стекло, орбы, встроенные шрифты (.ttf/.otf), экспорт .zip/.json и синхронизация шрифтов и форм.",
            onClick = { onNavigate(SettingsPage.THEMES) }
        )
        ActionItem(
            Icons.Rounded.Animation,
            "Анимации открытия клавиатуры",
            "7 выразительных стилей появления (Пружинный взлёт, Домино 3D, Ударная волна, Каскад рядов, Шторка, Оригами 3D, Цифровой дождь) с живым превью и быстрой проверкой (по умолчанию выключено).",
            onClick = { onNavigate(SettingsPage.ANIMATIONS) }
        )
        ActionItem(
            Icons.Rounded.MusicNote,
            "Свой звук для каждой клавиши",
            "Назначайте синтезированный звук или свой аудиофайл (.mp3, .ogg, .wav) для пробела, Enter, Backspace, Shift и отдельных букв — как в настройках, так и внутри своей темы.",
            onClick = { onNavigate(SettingsPage.FEEDBACK) }
        )
        ActionItem(
            Icons.Rounded.Gesture,
            "Нейросетевой свайп-набор и языки",
            "Более точный свайп-набор с контекстной языковой моделью, поддержка сингальского ввода, улучшенный Telex, обновлённый русский словарь и исправленное переключение языков.",
            onClick = { onNavigate(SettingsPage.LANGUAGES) }
        )
        ActionItem(
            Icons.Rounded.AutoAwesome,
            "Обновлённый интерфейс M3 Expressive",
            "Баннер новых обновлений сверху вкладок, адаптивная векторная иконка в заголовке, улучшенная анимация нижней навигации, кнопки «Отменить» и «Повторить действие» и полная английская локализация редактора.",
            onClick = { onNavigate(SettingsPage.ABOUT) }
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
        ToggleItem(Icons.AutoMirrored.Rounded.VolumeUp, "Звук нажатия клавиш", null, settings.ecoSound) { set("eco_sound", it) }
        ToggleItem(Icons.Rounded.Spellcheck, "Подсказки слов", null, settings.ecoSuggestions) { set("eco_suggestions", it) }
    }
}
