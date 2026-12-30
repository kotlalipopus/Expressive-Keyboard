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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PushPin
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
// 9. ПАНЕЛИ: ПЕРЕВОДЧИК, ЭМОДЗИ, GIF, БУФЕР, ГОЛОС
// ============================================================================

internal val PanelShape = RoundedCornerShape(24.dp)

@Composable
internal fun PillButton(text: String, bg: Color, fg: Color, font: FontFamily, onClick: () -> Unit) {
    Box(
        modifier = Modifier.height(44.dp).clip(CircleShape).background(bg).clickable(onClick = onClick).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1)
    }
}

@Composable
internal fun RepeatingBackspace(
    palette: KeyPalette,
    onDown: () -> Unit = {},
    onTick: () -> Unit = {},
    /** Есть ли что стирать: в пустом поле повтор не вибрирует и не шлёт пустые удаления. */
    canDelete: () -> Boolean = { true },
    onDelete: () -> Unit
) {
    val cb by rememberUpdatedState(onDelete)
    val cDown by rememberUpdatedState(onDown)
    val cTick by rememberUpdatedState(onTick)
    val cCanDelete by rememberUpdatedState(canDelete)
    Box(
        modifier = Modifier
            .size(width = 64.dp, height = 44.dp)
            .clip(CircleShape)
            .background(palette.func)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    cDown()
                    cb()
                    var interval = 420L
                    while (true) {
                        val ended = withTimeoutOrNull(interval) { awaitPressEnd(down.id) }
                        if (ended != null) break
                        if (cCanDelete()) {
                            cTick()
                            cb()
                        }
                        interval = 55L
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        GlyphIcon(Glyph.BACKSPACE, palette.onFunc, 20.dp)
    }
}

/** Язык в панели выбора перевода: код для настройки, название на самом языке и пояснение. */
private class TranslateLang(val code: String, val name: String, val sub: String)

/** Свои языки, потом разновидности английского, потом все остальные языки приложения по алфавиту. */
private fun translateLanguages(settings: KeyboardSettings): Triple<List<TranslateLang>, List<TranslateLang>, List<TranslateLang>> {
    fun of(l: KeyboardLanguage) = TranslateLang(l.id, l.spaceLabel.substringBefore(" · "), l.displayTitle().substringBefore(" ("))
    val english = EnglishVariants.LIST.map { (code, name, sub) -> TranslateLang(code, name, tr(sub)) }
    val mine = Languages.enabled(settings).filter { !it.id.startsWith("en-") && it.id != "en" }.map(::of)
    val mineIds = mine.map { it.code }.toSet()
    val rest = Languages.all.filter { !it.id.startsWith("en-") && it.id != "en" && it.id !in mineIds }.sortedBy { it.displayTitle() }.map(::of)
    return Triple(mine, english, rest)
}

@Composable
private fun TranslatePill(l: TranslateLang, target: String, palette: KeyPalette, font: FontFamily, onPick: (String) -> Unit) {
    val sel = l.code == target
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (sel) palette.accent else palette.func)
            .clickable { onPick(l.code) }
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(
            l.name, color = if (sel) palette.onAccent else palette.onFunc, fontFamily = font, fontWeight = FontWeight.ExtraBold,
            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            l.sub, color = (if (sel) palette.onAccent else palette.onFunc).copy(alpha = 0.65f), fontFamily = font,
            fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TranslateHeader(title: String, palette: KeyPalette, font: FontFamily) {
    Text(title, color = palette.muted, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

/** Перевод с автоопределением языка; нажатие на чип языка открывает панель выбора. Текст виден целиком. */
@Composable
internal fun TranslatorBar(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val isolated = LocalKeyboardIsolated.current
    val input = state.translatorInput
    val target = settings.translateTarget
    // Быстрое определение названия выбранного языка без сортировки всех 207+ языков при открытии переводчика
    val targetName = remember(target, Languages.extra) {
        EnglishVariants.LIST.firstOrNull { it.first == target }?.let { (code, _) ->
            "EN" + code.removePrefix("en").uppercase()
        } ?: Languages.all.firstOrNull { it.id == target }?.let { l ->
            if (l.id.startsWith("en")) "EN" + l.id.removePrefix("en").uppercase() else l.spaceLabel.substringBefore(" · ")
        } ?: target.uppercase()
    }
    var pick by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(input, target) {
        failed = false
        if (input.isBlank()) {
            state.translatorResult = ""
            state.translatorLoading = false
            return@LaunchedEffect
        }
        state.translatorResult = ""
        state.translatorLoading = true
        delay(280L)
        if (state.translatorInput != input) return@LaunchedEffect
        // Перевод без траты ИИ-квоты: наш edge-шлюз (Google 243 языка + Microsoft Edge MT) → прямой фолбэк + локальные варианты EN
        val hints = (listOf(state.language.id) + Languages.enabled(settings).map { it.id }).map { it.substringBefore('-') }.distinct()
        var r = Translator.translate(input, "auto", target, hints)
        if (r.isFailure) {
            delay(650L)
            if (state.translatorInput != input) return@LaunchedEffect
            r = Translator.translate(input, "auto", target, hints)
        }
        if (state.translatorInput == input) {
            state.translatorResult = r.getOrElse { "" }
            failed = r.isFailure
            state.translatorLoading = false
        }
    }
    if (pick) {
        val groups = remember(settings.languages, Languages.extra) { translateLanguages(settings) }
        Column(Modifier.fillMaxWidth().panelSurface(palette).padding(horizontal = 8.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    tr("Язык перевода"), color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp, modifier = Modifier.weight(1f).padding(start = 6.dp)
                )
                Box(Modifier.size(36.dp).clip(CircleShape).clickable { pick = false }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, null, tint = palette.muted, modifier = Modifier.size(20.dp))
                }
            }
            val gridState = rememberLazyGridState()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(108.dp),
                state = gridState,
                modifier = Modifier.fillMaxWidth().heightIn(max = if (settings.landscape) 120.dp else 230.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (groups.first.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { TranslateHeader(tr("Ваши языки"), palette, font) }
                    gridItems(groups.first) { TranslatePill(it, target, palette, font) { code -> if (!isolated) KeyboardPrefs.edit(context) { putString("translate_target", code) }; pick = false } }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { TranslateHeader(tr("Английский"), palette, font) }
                gridItems(groups.second) { TranslatePill(it, target, palette, font) { code -> if (!isolated) KeyboardPrefs.edit(context) { putString("translate_target", code) }; pick = false } }
                item(span = { GridItemSpan(maxLineSpan) }) { TranslateHeader(tr("Все языки"), palette, font) }
                gridItems(groups.third) { TranslatePill(it, target, palette, font) { code -> if (!isolated) KeyboardPrefs.edit(context) { putString("translate_target", code) }; pick = false } }
            }
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().panelSurface(palette).padding(6.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.clip(CircleShape).background(palette.func).clickable { pick = true }
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(tr("Авто") + " → $targetName", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // набранное: тап ставит курсор в любое слово — можно вернуться и исправить ранее набранное
            val inputScroll = rememberScrollState()
            var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
            val cursor = state.translatorCursor.coerceIn(0, input.length)
            LaunchedEffect(input, cursor, textLayout) {
                val layout = textLayout ?: return@LaunchedEffect
                if (inputScroll.maxValue <= 0) return@LaunchedEffect
                if (cursor >= input.length) inputScroll.scrollTo(inputScroll.maxValue)
                else {
                    val safeCursor = cursor.coerceIn(0, layout.layoutInput.text.length)
                    val r = layout.getCursorRect(safeCursor)
                    val viewport = inputScroll.viewportSize
                    when {
                        r.top < inputScroll.value -> inputScroll.scrollTo(r.top.toInt())
                        viewport > 0 && r.bottom > inputScroll.value + viewport ->
                            inputScroll.scrollTo((r.bottom - viewport).toInt())
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(max = 78.dp).verticalScroll(inputScroll)) {
                val empty = input.isEmpty()
                Text(
                    if (empty) tr("Печатайте — переведу") else input,
                    color = if (empty) palette.muted else palette.onLetter,
                    fontFamily = font, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth()
                        .then(
                            if (empty) Modifier else Modifier.pointerInput(input, textLayout) {
                                detectTapGestures { offset ->
                                    textLayout?.let { layout ->
                                        actions.setTranslatorCursor(layout.getOffsetForPosition(offset))
                                    }
                                }
                            }
                        )
                        .drawWithContent {
                            drawContent()
                            val layout = textLayout
                            if (!empty && layout != null) {
                                val safeCursor = cursor.coerceIn(0, layout.layoutInput.text.length)
                                val r = layout.getCursorRect(safeCursor)
                                drawRect(
                                    color = palette.accent,
                                    topLeft = Offset(r.left, r.top),
                                    size = Size(1.5.dp.toPx(), r.height)
                                )
                            }
                        },
                    onTextLayout = { textLayout = it }
                )
            }
            val result = when {
                input.isBlank() -> ""
                state.translatorLoading -> tr("Перевожу…")
                failed -> tr("Не удалось перевести — проверьте интернет")
                else -> state.translatorResult
            }
            if (result.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().heightIn(max = 150.dp).verticalScroll(rememberScrollState())) {
                    Text(result, color = palette.accent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
            }
        }
        if (input.isNotEmpty()) {
            val canSend = !state.translatorLoading && state.translatorResult.isNotBlank()
            Box(
                Modifier.size(40.dp).clip(CircleShape).clickable {
                    state.translatorInput = ""
                    state.translatorCursor = 0
                    state.translatorResult = ""
                    state.translatorLoading = false
                },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Close, null, tint = palette.muted, modifier = Modifier.size(20.dp))
            }
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(if (canSend) palette.accent else palette.func)
                    .clickable(enabled = canSend) { actions.insertTranslation() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Send, null,
                    tint = if (canSend) palette.onAccent else palette.muted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private data class EmojiSection(val id: String, val title: String, val icon: String, val emojis: List<String>)

/** Вертикальная прокрутка по всем категориям; нижние вкладки переходят к заголовкам. */
@Composable
internal fun EmojiPanel(recents: List<String>, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val cats = EmojiCatalog.categories
    var variantsOf by remember { mutableStateOf<EmojiItem?>(null) }
    val style = settings.emojiStyle
    val glyphSize = settings.emojiSizeDp.dp
    val emojiGap = settings.emojiSpacingDp.dp
    val cellHeight = (settings.emojiSizeDp + 4f + settings.emojiSpacingDp * 2f).dp
    val emojiFont = remember(settings.emojiFontVersion) { FontRepository.emoji(context, settings.emojiFontVersion) }
    val imageStyle = EmojiStyles.isImageStyle(style)
    val categorized = remember(cats, style, context) {
        cats.mapNotNull { category ->
            val emojis = category.items.filter {
                it.system || (imageStyle && EmojiStyles.has(context, style, it.index)) ||
                    style == EmojiStyles.CUSTOM || style == EmojiStyles.IOS
            }.map { it.emoji }
            if (emojis.isEmpty()) null else EmojiSection(category.id, category.title, category.icon, emojis)
        }
    }
    val recentTitle = tr("Недавние")
    val sections = remember(categorized, recents, recentTitle) {
        listOf(EmojiSection("recent", recentTitle, "🕒", recents)) + categorized
    }
    val starts = remember(sections) {
        var offset = 0
        sections.map { section ->
            offset.also { offset += 1 + section.emojis.size.coerceAtLeast(1) }
        }
    }
    val grid = rememberLazyGridState()
    val tabsRow = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val tab by remember(starts, grid) {
        derivedStateOf {
            if (!grid.canScrollForward && grid.canScrollBackward) starts.lastIndex
            else starts.indexOfLast { it <= grid.firstVisibleItemIndex }.coerceAtLeast(0)
        }
    }
    LaunchedEffect(tab) {
        if (tab + 1 !in tabsRow.layoutInfo.visibleItemsInfo.map { it.index }) {
            tabsRow.animateScrollToItem((tab - 1).coerceAtLeast(0))
        }
    }
    fun openSection(index: Int) {
        variantsOf = null
        starts.getOrNull(index)?.let { start -> scope.launch { grid.scrollToItem(start) } }
    }
    Column(Modifier.fillMaxSize().panelSurface(palette)) {
        val itemWithVariants = variantsOf
        if (itemWithVariants != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp))
                    .background(palette.accentSoft).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    (listOf(itemWithVariants.emoji) + itemWithVariants.variants).forEach { e ->
                        Box(
                            Modifier.size(cellHeight).clip(RoundedCornerShape(14.dp)).clickable {
                                actions.commitEmoji(e)
                                variantsOf = null
                            },
                            contentAlignment = Alignment.Center
                        ) { EmojiGlyph(e, glyphSize, style, emojiFont) }
                    }
                }
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { variantsOf = null }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, tr("Закрыть"), tint = palette.onAccentSoft, modifier = Modifier.size(20.dp))
                }
            }
        }
        // свайп влево-вправо по эмодзи — соседняя категория (в вертикальном режиме); при горизонтальной ленте скроллим сами эмодзи
        val dragMod = if (settings.emojiHorizontal) Modifier else Modifier.pointerInput(starts) {
            var dx = 0f
            detectHorizontalDragGestures(
                onDragStart = { dx = 0f },
                onDragEnd = {
                    val step = 56.dp.toPx()
                    if (dx <= -step) openSection(tab + 1)
                    else if (dx >= step) openSection(tab - 1)
                }
            ) { change, d -> change.consume(); dx += d }
        }
        Box(Modifier.weight(1f).fillMaxWidth().then(dragMod)) {
            if (settings.emojiHorizontal) {
                LazyHorizontalGrid(
                    rows = GridCells.Adaptive(cellHeight),
                    state = grid,
                    modifier = Modifier.fillMaxSize().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(emojiGap),
                    verticalArrangement = Arrangement.spacedBy(emojiGap),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    sections.forEach { section ->
                        item(key = section.id, span = { GridItemSpan(maxLineSpan) }, contentType = "heading") {
                            Box(
                                Modifier.fillMaxHeight().padding(horizontal = 6.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(12.dp)).background(palette.func.copy(alpha = 0.65f))
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(section.icon, fontSize = 15.sp)
                            }
                        }
                        if (section.emojis.isEmpty()) {
                            item(key = "${section.id}:empty", span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxHeight().padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(tr("Пока пусто"), color = palette.muted, fontFamily = font, fontSize = 12.sp)
                                }
                            }
                        }
                        gridItems(section.emojis, key = { "${section.id}:$it" }, contentType = { "emoji" }) { e ->
                            val item = remember(e) { EmojiCatalog.item(e) }
                            Box(
                                Modifier.width(cellHeight).clip(RoundedCornerShape(14.dp)).combinedClickable(
                                    onLongClick = item?.takeIf { it.variants.isNotEmpty() }?.let { withVariants ->
                                        { variantsOf = withVariants }
                                    }
                                ) { actions.commitEmoji(e) },
                                contentAlignment = Alignment.Center
                            ) {
                                EmojiGlyph(e, glyphSize, style, emojiFont)
                                if (item != null && item.variants.isNotEmpty() && item.emoji == e) {
                                    Box(
                                        Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 4.dp).size(4.dp)
                                            .clip(CircleShape).background(palette.muted)
                                    )
                                }
                            }
                        }
                    }
                    if (cats.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxHeight().padding(8.dp), contentAlignment = Alignment.Center) {
                            LoadingIndicator(Modifier.size(32.dp), color = palette.accent)
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(cellHeight),
                    state = grid,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(emojiGap),
                    verticalArrangement = Arrangement.spacedBy(emojiGap),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 6.dp)
                ) {
                    sections.forEach { section ->
                        item(key = section.id, span = { GridItemSpan(maxLineSpan) }, contentType = "heading") {
                            Text(section.title, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 4.dp),
                                color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                        if (section.emojis.isEmpty()) {
                            item(key = "${section.id}:empty", span = { GridItemSpan(maxLineSpan) }) {
                                Text(tr("Пока пусто"),
                                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp), color = palette.muted,
                                    fontFamily = font, fontSize = 12.sp)
                            }
                        }
                        gridItems(section.emojis, key = { "${section.id}:$it" }, contentType = { "emoji" }) { e ->
                            val item = remember(e) { EmojiCatalog.item(e) }
                            Box(
                                Modifier.height(cellHeight).clip(RoundedCornerShape(14.dp)).combinedClickable(
                                    onLongClick = item?.takeIf { it.variants.isNotEmpty() }?.let { withVariants ->
                                        { variantsOf = withVariants }
                                    }
                                ) { actions.commitEmoji(e) },
                                contentAlignment = Alignment.Center
                            ) {
                                EmojiGlyph(e, glyphSize, style, emojiFont)
                                if (item != null && item.variants.isNotEmpty() && item.emoji == e) {
                                    // точка в углу: у эмодзи есть тона кожи
                                    Box(
                                        Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 4.dp).size(4.dp)
                                            .clip(CircleShape).background(palette.muted)
                                    )
                                }
                            }
                        }
                    }
                    if (cats.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            LoadingIndicator(Modifier.size(32.dp), color = palette.accent)
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp, top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PillButton("ABC", palette.func, palette.onFunc, font) { actions.togglePanel(ActivePanel.KEYBOARD) }
            LazyRow(
                modifier = Modifier.weight(1f),
                state = tabsRow,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    Box(
                        Modifier.size(width = 40.dp, height = 36.dp).clip(CircleShape)
                            .clickable { actions.togglePanel(ActivePanel.EMOJI_SEARCH) },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Search, tr("Поиск эмодзи"), tint = palette.onLetter, modifier = Modifier.size(22.dp)) }
                }
                itemsIndexed(sections, key = { _, section -> section.id }) { i, section ->
                    val slot = if (section.id == "recent") "emoji_recent" else
                        "emoji_cat_${cats.indexOfFirst { it.id == section.id }}"
                    EmojiTab(tab == i, palette, slot, section.icon, style, emojiFont) { openSection(i) }
                }
            }
            RepeatingBackspace(
                palette,
                onDown = { actions.keyDown(KeyModel("", KeyType.BACKSPACE)) },
                onTick = { actions.keyTick() },
                canDelete = { actions.canDeleteBackward() }
            ) { actions.deleteBackward() }
        }
    }
}

@Composable
private fun EmojiTab(sel: Boolean, palette: KeyPalette, slot: String, icon: String, style: String, font: FontFamily?, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 40.dp, height = 36.dp).clip(CircleShape)
            .background(if (sel) palette.accentSoft else Color.Transparent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SlotIcon(slot, if (sel) palette.onAccentSoft else palette.onLetter, 22.dp) { EmojiGlyph(icon, 24.dp, style, font) }
    }
}

/** Поиск эмодзи: запрос печатается обычной клавиатурой, результаты — лентой над ней. */
@Composable
internal fun EmojiSearchBar(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val query = state.emojiQuery
    val cats = EmojiCatalog.categories
    val style = settings.emojiStyle
    val glyphSize = settings.emojiSizeDp.dp
    val cellSize = (settings.emojiSizeDp + 14f).dp
    val emojiFont = remember(settings.emojiFontVersion) { FontRepository.emoji(context, settings.emojiFontVersion) }
    // Поиск по всему каталогу — не работа для главного потока: пока он идёт, клавиатура должна успевать набирать.
    // Небольшая пауза склеивает быстрый набор: следующая буква отменяет предыдущий запрос.
    val recents = state.emojiRecents
    val results by produceState(
        initialValue = if (query.isBlank()) recents.mapNotNull { EmojiCatalog.item(it) }.distinct() else emptyList(),
        query, cats
    ) {
        if (query.isBlank()) {
            value = recents.mapNotNull { EmojiCatalog.item(it) }.distinct()
        } else {
            delay(40L)
            value = withContext(Dispatchers.Default) { EmojiCatalog.search(query) }
        }
    }
    Column(
        Modifier.fillMaxWidth().panelSurface(palette).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Search, null, tint = palette.muted, modifier = Modifier.padding(start = 6.dp).size(20.dp))
            Text(
                query.ifEmpty { tr("Найти эмодзи: кот, сердце, smile…") }, Modifier.weight(1f),
                color = if (query.isEmpty()) palette.muted else palette.onLetter, fontFamily = font, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { actions.togglePanel(ActivePanel.EMOJI) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Close, tr("Закрыть"), tint = palette.muted, modifier = Modifier.size(20.dp)) }
        }
        LazyRow(Modifier.fillMaxWidth().height(cellSize), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (results.isEmpty()) item {
                Box(Modifier.fillMaxHeight().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    Text(tr("Ничего не найдено"), color = palette.muted, fontFamily = font, fontSize = 14.sp)
                }
            }
            items(results.size) { i ->
                val item = results[i]
                Box(
                    Modifier.size(cellSize).clip(RoundedCornerShape(14.dp)).clickable { actions.commitEmoji(item.emoji) },
                    contentAlignment = Alignment.Center
                ) { EmojiGlyph(item.emoji, glyphSize, style, emojiFont) }
            }
        }
    }
}

/** Строка поиска GIF над клавиатурой: печатаете запрос, Enter или 🔍 — результаты в панели GIF. */
@Composable
internal fun GifSearchBar(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val query = state.gifQuery
    Row(
        Modifier.fillMaxWidth().height(48.dp).panelSurface(palette).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.Search, null, tint = palette.muted, modifier = Modifier.padding(start = 6.dp).size(20.dp))
        Text(
            query.ifEmpty { tr("Найти GIF: привет, котик, ура…") }, Modifier.weight(1f),
            color = if (query.isEmpty()) palette.muted else palette.onLetter, fontFamily = font, fontSize = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Box(
            Modifier.height(36.dp).clip(CircleShape).background(palette.accent)
                .clickable { actions.togglePanel(ActivePanel.GIF) }.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) { Text(tr("Найти"), color = palette.onAccent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
    }
}

@Composable
internal fun GifPanel(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val loader = remember { GifImageLoader.get(context) }
    // запрос из строки поиска важнее категории; cat == -1 — «Недавние»
    val search = state.gifQuery.trim()
    val recentsVersion = GifRecents.version
    val recentGifs = remember(recentsVersion) { GifRecents.list(context) }
    var cat by remember { mutableIntStateOf(if (recentGifs.isNotEmpty()) -1 else 0) }
    val showRecents = cat == -1 && search.isEmpty()
    val online = GifCatalog.online(settings.klipyKey, settings.giphyKey)
    val gifs = remember { mutableStateListOf<TenorGifResult>() }
    var next by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val safeCat = cat.coerceIn(0, GifCatalog.categories.lastIndex)
    val (title, catQuery) = GifCatalog.categories[safeCat]
    val query = search.ifEmpty { catQuery }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    suspend fun load(reset: Boolean) {
        if (loading || showRecents) return
        loading = true
        val page = GifCatalog.fetch(title, query, if (reset) null else next, settings.klipyKey, settings.giphyKey)
        if (reset) gifs.clear()
        gifs.addAll(page.items.filter { n -> gifs.none { it.id == n.id } })
        next = page.next
        error = page.error
        loading = false
    }
    LaunchedEffect(showRecents, query, settings.klipyKey, settings.giphyKey) {
        if (showRecents) {
            loading = false
            error = null
            next = null
            grid.scrollToItem(0)
            return@LaunchedEffect
        }
        next = null
        loading = false
        load(true)
        grid.scrollToItem(0)
    }
    val displayedGifs = if (showRecents) recentGifs else gifs
    // докручено почти до конца — следующая страница
    val nearEnd by remember { derivedStateOf { !showRecents && grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= gifs.size - 8 } == true } }
    LaunchedEffect(nearEnd, next, showRecents) {
        if (!showRecents && nearEnd && next != null && !loading) load(false)
    }

    Column(
        modifier = Modifier.fillMaxSize().panelSurface(palette).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // поиск: открывает строку над клавиатурой
            Box(
                Modifier.clip(CircleShape).background(if (search.isNotEmpty()) palette.accent else palette.func)
                    .clickable { actions.togglePanel(ActivePanel.GIF_SEARCH) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Search, tr("Поиск"), tint = if (search.isNotEmpty()) palette.onAccent else palette.onFunc, modifier = Modifier.size(16.dp))
                    if (search.isNotEmpty()) {
                        Text(search.take(18), color = palette.onAccent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
            if (recentGifs.isNotEmpty()) {
                val sel = showRecents
                Box(
                    Modifier.clip(CircleShape).background(if (sel) palette.accent else palette.func)
                        .clickable {
                            cat = -1
                            if (state.gifQuery.isNotEmpty()) state.gifQuery = ""
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("🕒 " + tr("Недавние"), color = if (sel) palette.onAccent else palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
            GifCatalog.categories.forEachIndexed { i, (label, _) ->
                val sel = i == cat && search.isEmpty()
                Box(
                    Modifier.clip(CircleShape).background(if (sel) palette.accent else palette.func)
                        .clickable {
                            cat = i
                            // категория сбрасывает поиск
                            if (state.gifQuery.isNotEmpty()) state.gifQuery = ""
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(tr(label), color = if (sel) palette.onAccent else palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
        if (!online && !showRecents) {
            Text(
                tr("Сейчас — встроенная подборка. Чтобы искать любые GIF, добавьте бесплатный ключ KLIPY в настройках → «Буфер обмена и GIF»."),
                color = palette.muted, fontFamily = font, fontSize = 12.sp, lineHeight = 15.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 110.dp),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                gridItems(displayedGifs, key = { it.id }) { gif ->
                    Box(
                        Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(14.dp)).background(palette.func)
                            .clickable { actions.commitGif(gif) }
                    ) {
                        AsyncImage(
                            model = gif.previewUrl,
                            imageLoader = loader,
                            contentDescription = gif.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                if (loading) item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(30.dp), color = palette.accent)
                    }
                }
            }
            if (!loading && displayedGifs.isEmpty()) {
                Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (error != null) tr("Не удалось загрузить GIF: {0}", error.orEmpty()) else tr("Ничего не найдено"),
                        color = palette.muted, fontFamily = font, fontSize = 14.sp, textAlign = TextAlign.Center
                    )
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        PillButton(tr("Повторить"), palette.func, palette.onFunc, font) { scope.launch { load(true) } }
                    }
                }
            }
        }
    }
}

/** Нажатие — вставить, ✕ — удалить запись, 📌 (или долгое нажатие) — закрепить: закреплённые не стираются «Очистить». */
@Composable
internal fun ClipboardPanel(state: KeyboardState, actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val context = LocalContext.current
    val isolated = LocalKeyboardIsolated.current
    val pinned = state.pinnedClips.toList()
    var onlyPinned by remember { mutableStateOf(false) }
    val activeOnlyPinned = onlyPinned && pinned.isNotEmpty()
    val unpinned = state.clipboard.filter { it !in pinned }
    val items = when {
        activeOnlyPinned -> pinned
        settings.clipboardPinnedTop -> pinned + unpinned
        else -> unpinned + pinned
    }
    val needPhotoPerm = !BuildConfig.IS_PLAY_BUILD && !isolated && settings.clipScreenshots && !settings.clipScreenshotsBannerDismissed && !settings.incognito && !ClipStore.hasPhotoAccess(context)
    Column(
        modifier = Modifier.fillMaxSize().panelSurface(palette).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // высота шапки постоянная — записи не прыгают, когда «Очистить» пропадает
        Row(
            Modifier.fillMaxWidth().height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(tr("Буфер обмена"), Modifier.weight(1f), color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            if (pinned.isNotEmpty()) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .background(if (activeOnlyPinned) palette.accent else palette.func)
                        .clickable { onlyPinned = !onlyPinned },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (activeOnlyPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                        tr("Закреплённые"),
                        tint = if (activeOnlyPinned) palette.onAccent else palette.onFunc,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (!activeOnlyPinned && items.size > pinned.size) {
                PillButton(tr("Очистить"), palette.func, palette.onFunc, font) { actions.clearClipboard() }
            }
        }
        if (needPhotoPerm) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.func)
                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    tr(if (ClipStore.hasLimitedPhotoAccess(context)) "Скриншоты: выберите «Все фото»" else "Скриншоты: нужен доступ к фото"),
                    Modifier.weight(1f), color = palette.onFunc, fontFamily = font, fontSize = 12.sp, maxLines = 2
                )
                PillButton(tr("Разрешить"), palette.accent, palette.onAccent, font) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable {
                            KeyboardPrefs.edit(context) { putBoolean("clip_screenshots_banner_dismissed", true) }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        tr("Скрыть"),
                        tint = palette.onFunc.copy(alpha = 0.72f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        if (items.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(tr("Скопируйте текст или картинку — они появятся здесь"), color = palette.muted, fontFamily = font)
            }
        } else {
            val scale = settings.clipboardScale.coerceIn(0.70f, 1.25f)
            val cols = if (scale <= 0.82f) 3 else 2
            val gap = (8f * scale).coerceIn(5f, 10f).dp
            val tileCorner = (16f * scale).coerceIn(11f, 20f).dp
            val tilePad = (12f * scale).coerceIn(7f, 15f).dp
            val btnSize = (28f * scale).coerceIn(22f, 32f).dp
            val btnIcon = (16f * scale).coerceIn(13f, 18f).dp
            val textSp = (14f * scale).coerceIn(10.5f, 17f).sp
            val imgH = (112f * scale).coerceIn(74f, 140f).dp
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(gap),
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                gridItems(items, key = { it }) { t ->
                    val isPinned = t in pinned
                    val image = ClipImages.isImage(t)
                    Box(
                        Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(tileCorner))
                            .background(if (isPinned) palette.accentSoft else palette.onLetter.copy(alpha = 0.07f).compositeOver(palette.letter))
                            .then(if (isPinned) Modifier.border(1.5.dp, palette.accent.copy(alpha = 0.6f), RoundedCornerShape(tileCorner)) else Modifier)
                            .combinedClickable(onLongClick = { actions.togglePinClip(t) }) { actions.commitClip(t) }
                    ) {
                        if (image) {
                            // картинка — во всю плитку, как в Gboard
                            ClipThumb(t, Modifier.fillMaxWidth().height(imgH), palette.func)
                        } else {
                            Text(
                                t, color = if (isPinned) palette.onAccentSoft else palette.onLetter, fontFamily = font, fontSize = textSp,
                                maxLines = if (scale <= 0.82f) 3 else 4, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = tilePad, top = tilePad, bottom = tilePad, end = btnSize + 4.dp)
                            )
                        }
                        // на картинке значки — на тёмной подложке, чтобы читались на любом фоне
                        val badgeBg = if (image) Color.Black.copy(alpha = 0.45f) else Color.Transparent
                        val badgeFg = if (image) Color.White else palette.muted
                        Column(Modifier.align(Alignment.TopEnd).padding(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Box(
                                Modifier.size(btnSize).clip(CircleShape).background(badgeBg).clickable { actions.removeClip(t) },
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.Close, tr("Удалить"), tint = badgeFg, modifier = Modifier.size(btnIcon)) }
                            Box(
                                Modifier.size(btnSize).clip(CircleShape).background(badgeBg).clickable { actions.togglePinClip(t) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, tr("Закрепить"),
                                    tint = if (isPinned) palette.accent else badgeFg, modifier = Modifier.size(btnIcon)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VoicePanel(
    state: KeyboardState,
    actions: KeyboardActions,
    voice: VoiceInput,
    palette: KeyPalette,
    font: FontFamily,
    spec: WavySpec
) {
    val listening = voice.listening
    val processing = voice.processing
    val whisper = voice.whisperMode
    // вращение крутится только во время записи или распознавания — в покое панель не перерисовывается каждый кадр
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(listening, processing) {
        if (listening || processing) {
            while (true) {
                rotation.animateTo(rotation.value + 360f, tween(if (processing) 2600 else 9000, easing = LinearEasing))
            }
        } else {
            rotation.snapTo(rotation.value % 360f)
            rotation.animateTo(if (rotation.value > 180f) 360f else 0f, spring(dampingRatio = 0.6f, stiffness = 200f))
        }
    }
    Column(
        modifier = Modifier.fillMaxSize().panelSurface(palette).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                (if (whisper) "Whisper" else tr("Голосовой ввод")) + " · ${state.language.label}",
                color = palette.onLetter,
                fontFamily = font,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
            )
            if (whisper && listening) {
                val mins = voice.elapsedSec / 60
                val secs = voice.elapsedSec % 60
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.accent.copy(alpha = 0.16f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(palette.accent)
                        )
                        Text(
                            String.format(java.util.Locale.US, "%d:%02d", mins, secs),
                            color = palette.accent,
                            fontFamily = font,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .size(108.dp)
                .graphicsLayer {
                    val s = if (listening) 1f + (voice.rms.coerceIn(0f, 10f) / 10f) * 0.22f else 1f
                    scaleX = s
                    scaleY = s
                }
                .then(
                    LocalSkin.current?.buttons?.let { b -> Modifier.skinButtonSurface(b, palette, listening || processing, spec = spec) }
                        ?: Modifier.wavyBackground(spec, if (listening || processing) palette.accent else palette.func) { rotation.value % 360f }
                )
                .clickable(
                    enabled = !processing,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { actions.toggleVoice() },
            contentAlignment = Alignment.Center
        ) {
            val idleTint = LocalSkin.current?.buttons?.text ?: palette.onFunc
            when {
                processing -> CircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    color = palette.onAccent,
                    strokeWidth = 3.5.dp
                )
                whisper && listening -> Icon(
                    Icons.Rounded.Check,
                    contentDescription = tr("Готово"),
                    tint = palette.onAccent,
                    modifier = Modifier.size(44.dp)
                )
                else -> Icon(
                    Icons.Outlined.Mic,
                    contentDescription = null,
                    tint = if (listening) palette.onAccent else idleTint,
                    modifier = Modifier.size(44.dp)
                )
            }
        }
        Text(
            voice.partial.ifEmpty { voice.status },
            color = if (voice.partial.isNotEmpty() || processing) palette.accent else palette.muted,
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (!voice.permissionGranted) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(tr("Разрешить микрофон"), palette.accent, palette.onAccent, font) { actions.requestMicPermission() }
                PillButton(tr("Другой голосовой ввод"), palette.func, palette.onFunc, font) { actions.openVoiceFallback() }
            }
        } else if (whisper && listening) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(tr("Отмена"), palette.func, palette.onFunc, font) { actions.cancelVoice() }
                PillButton(tr("Готово"), palette.accent, palette.onAccent, font) { actions.toggleVoice() }
            }
        } else if (voice.needsFallback) {
            PillButton(tr("Другой голосовой ввод"), palette.accent, palette.onAccent, font) { actions.openVoiceFallback() }
        }
    }
}

@Immutable
internal data class PluginTab(
    val key: String,
    val icon: String,
    val title: String,
    val plugin: KeyboardPlugin,
    val pack: SymbolPack?,
    val panel: ScriptPanel? = null
)

/** Кнопка на вкладке действий: декларативное действие плагина или кнопка скрипта. */
@Immutable
internal data class PluginEntry(val icon: String, val title: String, val actionIndex: Int, val buttonId: String?)

@Composable
internal fun PluginsPanel(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val active = PluginRepository.active
    val scriptButtons = ScriptHost.buttons
    val scriptPanels = ScriptHost.panels
    val tabs = remember(active, scriptButtons, scriptPanels) {
        buildList {
            for (p in active) {
                if (p.actions.isNotEmpty() || scriptButtons.any { it.pluginId == p.id }) add(PluginTab("${p.id}#a", p.icon, p.name, p, null))
                scriptPanels.filter { it.pluginId == p.id }.forEach { sp -> add(PluginTab("${p.id}#p:${sp.id}", sp.icon, sp.title, p, null, sp)) }
                p.symbols.forEachIndexed { i, s -> add(PluginTab("${p.id}#s$i", s.icon, s.title, p, s)) }
            }
        }
    }
    val selected = tabs.indexOfFirst { it.key == state.pluginTab }.coerceAtLeast(0)
    val tab = tabs.getOrNull(selected)
    Column(Modifier.fillMaxSize().panelSurface(palette)) {
        if (tab == null) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
            ) {
                Icon(Icons.Rounded.Extension, null, tint = palette.muted, modifier = Modifier.size(36.dp))
                Text(
                    tr("Нет плагинов с действиями или символами"),
                    color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                )
                PillButton(tr("Открыть плагины"), palette.accent, palette.onAccent, font) { actions.openSettings() }
            }
        } else {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(tabs, key = { _, t -> t.key }) { i, t ->
                    val sel = i == selected
                    // вкладка всегда таблетка: квадратная выбранная вкладка выбивалась из скруглённой панели
                    val bg by animateColorAsState(if (sel) palette.accent else palette.func, tween(180), label = "ptabBg")
                    val fg by animateColorAsState(if (sel) palette.onAccent else palette.onFunc, tween(180), label = "ptabFg")
                    Row(
                        Modifier.height(36.dp).clip(CircleShape)
                            .background(bg)
                            .clickable { state.pluginTab = t.key }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpecIcon(t.icon, fg, 18.dp)
                        Text(
                            tr(t.title), color = fg, fontFamily = font,
                            fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1
                        )
                    }
                }
            }
            val pack = tab.pack
            val scriptPanel = tab.panel
            if (scriptPanel != null) {
                ScriptPanelView(scriptPanel, palette, font, Modifier.weight(1f).fillMaxWidth())
            } else if (pack != null) {
                val maxLen = remember(pack) { pack.items.maxOfOrNull { it.length } ?: 1 }
                val medium = maxLen in 2..3
                val wide = maxLen > 3
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(when { wide -> 96.dp; medium -> 60.dp; else -> 46.dp }),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    gridItems(pack.items) { s ->
                        Box(
                            Modifier.height(46.dp).clip(RoundedCornerShape(14.dp))
                                .background(if (wide || medium) palette.letter else Color.Transparent)
                                .clickable { actions.commitSymbol(s) }.padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                tr(s), color = palette.onLetter, fontFamily = font,
                                fontSize = when { wide -> 14.sp; medium -> 17.sp; else -> 24.sp },
                                fontWeight = if (medium) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                val plugin = tab.plugin
                val entries = remember(plugin, scriptButtons) {
                    plugin.actions.mapIndexed { i, a -> PluginEntry(a.icon, a.title, i, null) } +
                        scriptButtons.filter { it.pluginId == plugin.id }.map { PluginEntry(it.icon, it.title, -1, it.id) }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    gridItems(entries) { e ->
                        val interaction = remember { MutableInteractionSource() }
                        val down by interaction.collectIsPressedAsState()
                        val corner by animateDpAsState(if (down) 26.dp else 16.dp, spring(dampingRatio = 0.55f, stiffness = 700f), label = "pact")
                        Row(
                            Modifier.height(48.dp).clip(RoundedCornerShape(corner)).background(palette.letter)
                                .clickable(interactionSource = interaction, indication = null) {
                                    if (e.buttonId != null) actions.runScriptButton(plugin.id, e.buttonId) else actions.runPluginAction(plugin.id, e.actionIndex)
                                }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SpecIcon(e.icon, palette.onLetter, 18.dp)
                            Text(
                                tr(e.title), color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.Bold,
                                fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val ctx = LocalContext.current
            val settings = KeyboardPrefs.observe().value
            PillButton("ABC", palette.func, palette.onFunc, font) { actions.togglePanel(ActivePanel.KEYBOARD) }
            val autoRet = settings.symbolMenuReturnToKeyboard
            Surface(
                onClick = {
                    actions.keyTick()
                    KeyboardPrefs.edit(ctx) { putBoolean("symbol_menu_return_keyboard", !autoRet) }
                },
                shape = CircleShape,
                color = if (autoRet) palette.accent else palette.func
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardReturn,
                        tr("Возврат к буквам после символа"),
                        tint = if (autoRet) palette.onAccent else palette.onFunc,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        tr("Авто"),
                        color = if (autoRet) palette.onAccent else palette.onFunc,
                        fontFamily = font,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }
            Text(
                tr(state.pluginStatus), Modifier.weight(1f), color = palette.muted, fontFamily = font, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
            )
            RepeatingBackspace(
                palette,
                onDown = { actions.keyDown(KeyModel("", KeyType.BACKSPACE)) },
                onTick = { actions.keyTick() },
                canDelete = { actions.canDeleteBackward() }
            ) { actions.deleteBackward() }
        }
    }
}
// ----------------------------------------------------------------------------- панели скриптов

/** Панель, которую рисует скрипт плагина: render() вызывается заново после kb.refresh(). */
@Composable
internal fun ScriptPanelView(panel: ScriptPanel, palette: KeyPalette, font: FontFamily, modifier: Modifier) {
    val tick = ScriptHost.renderTick
    var clicks by remember { mutableIntStateOf(0) }
    val nodes = remember(panel, tick, clicks) { ScriptHost.render(panel) }
    val onClick: (ScriptCall, Any?) -> Unit = { call, value ->
        ScriptHost.invoke(call, value)
        clicks++
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        for (n in nodes) ScriptNode(n, palette, font, onClick)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScriptNode(n: UiNode, palette: KeyPalette, font: FontFamily, onClick: (ScriptCall, Any?) -> Unit) {
    when (n) {
        is UiNode.Text -> Text(
            tr(n.text), color = n.color?.let { Color(it) } ?: palette.onLetter,
            fontFamily = if (n.mono) FontFamily.Monospace else font, fontSize = n.size.sp,
            fontWeight = if (n.bold) FontWeight.ExtraBold else FontWeight.Medium,
            fontStyle = if (n.italic) androidx.compose.ui.text.font.FontStyle.Italic else null,
            textAlign = when (n.align) {
                "center" -> TextAlign.Center
                "end", "right" -> TextAlign.End
                else -> TextAlign.Start
            },
            maxLines = n.maxLines, overflow = TextOverflow.Ellipsis,
            modifier = if (n.align != "start") Modifier.fillMaxWidth() else Modifier
        )
        is UiNode.Button -> {
            val bg = n.color?.let { Color(it) } ?: if (n.accent) palette.accent else palette.letter
            val fg = n.textColor?.let { Color(it) } ?: if (n.accent) palette.onAccent else palette.onLetter
            val enabled = !n.disabled && (n.action != null || n.longAction != null)
            Row(
                Modifier.then(if (n.wide) Modifier.fillMaxWidth() else Modifier).height(44.dp).clip(RoundedCornerShape(18.dp))
                    .background(if (n.disabled) bg.copy(alpha = bg.alpha * 0.4f) else bg)
                    .combinedClickable(
                        enabled = enabled,
                        onLongClick = n.longAction?.let { la -> { onClick(la, n.value) } }
                    ) { n.action?.let { onClick(it, n.value) } }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                if (n.icon.isNotEmpty()) SpecIcon(n.icon, fg, 18.dp)
                if (n.text.isNotEmpty()) Text(tr(n.text), color = fg, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
            }
        }
        is UiNode.Input -> {
            val empty = n.value.isEmpty()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (n.title.isNotEmpty()) Text(tr(n.title), color = palette.muted, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(16.dp)).background(palette.letter)
                        .border(1.5.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                        .clickable { ScriptHost.openInput(n) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("✎", color = palette.accent, fontSize = 14.sp)
                    Text(
                        if (empty) tr(n.hint).ifEmpty { tr("Нажмите, чтобы ввести") } else n.value,
                        color = if (empty) palette.muted else palette.onLetter, fontFamily = font, fontSize = 14.sp,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        is UiNode.Toggle -> Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.letter)
                .clickable(enabled = n.action != null) { n.action?.let { onClick(it, !n.checked) } }
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr(n.text), color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Switch(
                checked = n.checked, onCheckedChange = { v -> n.action?.let { onClick(it, v) } },
                colors = SwitchDefaults.colors(checkedTrackColor = palette.accent, checkedThumbColor = palette.onAccent)
            )
        }
        is UiNode.Slider -> {
            var v by remember(n.value) { mutableFloatStateOf(n.value) }
            Column(Modifier.fillMaxWidth()) {
                if (n.text.isNotEmpty()) {
                    val shown = if (n.step >= 1f || (n.max - n.min) >= 20f) v.roundToInt().toString() else "%.2f".format(v)
                    Text("${tr(n.text)}: $shown", color = palette.onLetter, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Slider(
                    value = v,
                    onValueChange = { x -> v = if (n.step > 0f) (kotlin.math.round((x - n.min) / n.step) * n.step + n.min).coerceIn(n.min, n.max) else x },
                    onValueChangeFinished = { n.action?.let { onClick(it, v.toDouble()) } },
                    valueRange = n.min..n.max,
                    colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent)
                )
            }
        }
        is UiNode.Progress -> {
            val p = n.value
            if (p == null) LinearWavyProgressIndicator(Modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.letter)
            else LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.letter)
        }
        is UiNode.Divider -> HorizontalDivider(color = palette.muted.copy(alpha = 0.3f))
        is UiNode.Box -> {
            val shape = RoundedCornerShape(n.radius.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(n.color?.let { Color(it) } ?: palette.letter)
                    .then(if (n.border != null) Modifier.border(1.5.dp, Color(n.border), shape) else Modifier)
                    .clickable(enabled = n.action != null) { n.action?.let { onClick(it, n.value) } }
                    .padding(n.padding.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (c in n.children) ScriptNode(c, palette, font, onClick)
            }
        }
        is UiNode.Tabs -> Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (item in n.items) {
                val sel = item.value == n.selected || item.text == n.selected?.toString()
                Row(
                    Modifier.clip(CircleShape).background(if (sel) palette.accent else palette.func)
                        .clickable(enabled = n.action != null) { n.action?.let { onClick(it, item.value) } }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val fg = if (sel) palette.onAccent else palette.onFunc
                    if (item.icon.isNotEmpty()) SpecIcon(item.icon, fg, 16.dp)
                    if (item.text.isNotEmpty()) Text(tr(item.text), color = fg, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        is UiNode.Canvas -> {
            val dens = LocalDensity.current.density
            ScriptCanvas(n.items,
                Modifier.fillMaxWidth().height(n.height.dp).clip(RoundedCornerShape(16.dp))
                    .then(
                        if (n.action != null) Modifier.pointerInput(n.action) {
                            detectTapGestures { p -> onClick(n.action, mapOf("x" to (p.x / dens).toDouble(), "y" to (p.y / dens).toDouble())) }
                        } else Modifier
                    )
            )
        }
        is UiNode.Scroll -> {
            val sized = if (n.height > 0f) Modifier.heightIn(max = n.height.dp) else Modifier
            if (n.horizontal) Row(
                Modifier.fillMaxWidth().then(sized).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (c in n.children) ScriptNode(c, palette, font, onClick)
            } else Column(
                Modifier.fillMaxWidth().then(sized).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (c in n.children) ScriptNode(c, palette, font, onClick)
            }
        }
        is UiNode.Row -> FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in n.children) ScriptNode(c, palette, font, onClick)
        }
        is UiNode.Column -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in n.children) ScriptNode(c, palette, font, onClick)
        }
        is UiNode.Grid -> if (n.columns > 0) {
            // фиксированное число колонок: ширина ячейки считается от ширины панели, а не от dpi
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in n.items.chunked(n.columns)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (item in row) {
                            ScriptGridItem(item, n, palette, font, onClick, Modifier.weight(1f))
                        }
                        repeat(n.columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        } else FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (item in n.items) {
                ScriptGridItem(item, n, palette, font, onClick, Modifier.widthIn(min = n.minWidth.dp))
            }
        }
        is UiNode.Spacer -> Spacer(Modifier.height(n.size.dp))
        is UiNode.Image -> {
            val img = remember(n.src) { IconStore.decodeDataUri(n.src) }
            if (img != null) Image(
                img, null,
                Modifier.size(n.size.dp).clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = n.action != null) { n.action?.let { onClick(it, n.value) } }
            )
        }
        is UiNode.Error -> Text("⚠ ${n.message}", color = palette.accent, fontFamily = font, fontSize = 13.sp)
    }
}

/** Ячейка сетки мода: одинаковая ширина в режиме фиксированных колонок, иначе — по minWidth. */
@Composable
private fun ScriptGridItem(
    item: GridItem,
    grid: UiNode.Grid,
    palette: KeyPalette,
    font: FontFamily,
    onClick: (ScriptCall, Any?) -> Unit,
    modifier: Modifier
) {
    Row(
        modifier.height(grid.height.dp).clip(RoundedCornerShape(14.dp))
            .background(palette.letter.copy(alpha = palette.letter.alpha * 0.7f))
            .clickable(enabled = grid.action != null) { grid.action?.let { onClick(it, item.value) } }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
    ) {
        if (item.icon.isNotEmpty()) SpecIcon(item.icon, palette.onLetter, 20.dp)
        if (item.text.isNotEmpty()) Text(
            tr(item.text), color = palette.onLetter, fontFamily = font,
            fontSize = if (item.text.length <= 2) 22.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Поле ввода мода над клавиатурой: заголовок, набранный текст, ← закрыть, ✓ отправить. */
@Composable
internal fun ScriptInputBar(actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val text = ScriptHost.promptText
    val title = ScriptHost.promptTitle
    Row(
        Modifier.fillMaxWidth().panelSurface(palette).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(palette.func).clickable { actions.scriptPromptDone(false) },
            contentAlignment = Alignment.Center
        ) { Text("←", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
        Column(Modifier.weight(1f)) {
            if (title.isNotEmpty()) Text(tr(title), color = palette.accent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1)
            Text(
                if (text.isEmpty()) tr(ScriptHost.promptHint).ifEmpty { tr("Введите текст") } else text + "▏",
                color = if (text.isEmpty()) palette.muted else palette.onLetter,
                fontFamily = font, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(palette.accent).clickable { actions.scriptPromptDone(true) },
            contentAlignment = Alignment.Center
        ) { Text("✓", color = palette.onAccent, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
    }
}

/**
 * Панель ИИ над клавиатурой (как инструменты письма Gboard в PixelBoard): исправить, тон, короче, эмодзи, дописать
 * и своё указание. Работает с выделением или со всем текстом поля; последнюю правку можно отменить.
 */
private enum class AiBarStage { TOOLS, REPLIES, PROMPT }

@Composable
internal fun SnippetsPanel(actions: KeyboardActions, settings: KeyboardSettings, palette: KeyPalette, font: FontFamily) {
    val snippets = remember(settings.userSnippets) { UserSnippets.parse(settings.userSnippets) }
    Column(Modifier.fillMaxSize().panelSurface(palette)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                tr("Сниппеты"),
                color = palette.onLetter,
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(palette.func).clickable { actions.openSettings() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Settings, tr("Настройки"), tint = palette.onFunc, modifier = Modifier.size(17.dp))
            }
        }
        if (snippets.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        tr("Пока нет сниппетов"),
                        color = palette.onLetter,
                        fontFamily = font,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        tr("Добавьте шаблоны в Настройки → Сниппеты, чтобы вставлять их в одно нажатие"),
                        color = palette.muted,
                        fontFamily = font,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                gridItems(snippets) { item ->
                    Surface(
                        onClick = {
                            actions.keyTick()
                            actions.commitText(item.content)
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = palette.letter
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                item.title,
                                color = palette.accent,
                                fontFamily = font,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                item.content,
                                color = palette.onLetter,
                                fontFamily = font,
                                fontSize = 13.sp,
                                lineHeight = 17.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp, top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            PillButton("ABC", palette.func, palette.onFunc, font) { actions.togglePanel(ActivePanel.KEYBOARD) }
            RepeatingBackspace(
                palette,
                onDown = { actions.keyDown(KeyModel("", KeyType.BACKSPACE)) },
                onTick = { actions.keyTick() },
                canDelete = { actions.canDeleteBackward() }
            ) { actions.deleteBackward() }
        }
    }
}

@Composable
private fun AiSkeleton(palette: KeyPalette, label: String = "", font: FontFamily = FontFamily.Default) {
    val trAnim = rememberInfiniteTransition(label = "aiSkeleton")
    val shift by trAnim.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1250, easing = LinearEasing), RepeatMode.Restart),
        label = "aiSkeletonShift"
    )
    val lineWidths = remember { listOf(0.96f, 0.88f, 0.92f, 0.78f, 0.85f, 0.54f) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (label.isNotEmpty()) {
            Text(label, color = palette.muted, fontFamily = font, fontSize = 12.sp)
        }
        lineWidths.forEachIndexed { idx, w ->
            val phase = ((shift - idx * 0.13f) % 1f + 1f) % 1f
            Box(
                Modifier
                    .fillMaxWidth(w)
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .drawBehind {
                        val width = size.width
                        val x = -width * 0.8f + phase * width * 2.6f
                        drawRect(
                            Brush.linearGradient(
                                colors = listOf(
                                    palette.func.copy(alpha = 0.45f),
                                    palette.accent.copy(alpha = 0.36f),
                                    palette.func.copy(alpha = 0.45f)
                                ),
                                start = Offset(x, 0f),
                                end = Offset(x + width * 0.65f, size.height)
                            )
                        )
                    }
            )
        }
    }
}

@Composable
private fun ScrollableTextWithBar(
    modifier: Modifier,
    scrollState: ScrollState,
    barColor: Color,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(end = 10.dp)
                .verticalScroll(scrollState),
            content = content
        )
        if (scrollState.maxValue > 0) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .width(4.dp)
                    .drawBehind {
                        val total = size.height + scrollState.maxValue
                        if (total <= 0f) return@drawBehind
                        val thumbH = (size.height * (size.height / total)).coerceIn(22.dp.toPx(), size.height)
                        val trackFree = (size.height - thumbH).coerceAtLeast(0f)
                        val frac = (scrollState.value.toFloat() / scrollState.maxValue.toFloat()).coerceIn(0f, 1f)
                        val top = frac * trackFree
                        drawRoundRect(
                            color = barColor.copy(alpha = 0.14f),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                        drawRoundRect(
                            color = barColor.copy(alpha = 0.62f),
                            topLeft = Offset(0f, top),
                            size = Size(size.width, thumbH),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        )
                    }
            )
        }
    }
}

@Composable
private fun PromptCursorText(
    value: String,
    placeholder: String,
    textColor: Color,
    placeholderColor: Color,
    cursorColor: Color,
    font: FontFamily,
    modifier: Modifier = Modifier
) {
    val blink = rememberInfiniteTransition(label = "promptCursor")
    val cursorAlpha by blink.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = 1060
                1f at 0
                1f at 480
                0f at 530
                0f at 1010
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "promptCursorAlpha"
    )
    val scroll = rememberScrollState()
    LaunchedEffect(value) {
        scroll.scrollTo(scroll.maxValue)
    }
    val annotated = buildAnnotatedString {
        if (value.isEmpty()) {
            withStyle(SpanStyle(color = cursorColor.copy(alpha = cursorAlpha), fontWeight = FontWeight.Bold)) {
                append("|")
            }
            withStyle(SpanStyle(color = placeholderColor)) {
                append(placeholder)
            }
        } else {
            withStyle(SpanStyle(color = textColor)) {
                append(value)
            }
            withStyle(SpanStyle(color = cursorColor.copy(alpha = cursorAlpha), fontWeight = FontWeight.Bold)) {
                append("|")
            }
        }
    }
    Box(
        modifier
            .heightIn(min = 24.dp, max = 88.dp)
            .verticalScroll(scroll)
    ) {
        Text(
            text = annotated,
            fontFamily = font,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )
    }
}

private val diffTokenRegex = Regex("\\S+|\\s+")

private fun buildDiffAnnotatedText(original: String, updated: String, highlightBg: Color): AnnotatedString {
    if (original.isBlank() || original == updated) return AnnotatedString(updated)
    val a = diffTokenRegex.findAll(original).map { it.value }.toList()
    val b = diffTokenRegex.findAll(updated).map { it.value }.toList()
    if (a.size * b.size > 40_000) return AnnotatedString(updated)
    val m = a.size
    val n = b.size
    val dp = Array(m + 1) { IntArray(n + 1) }
    for (i in m - 1 downTo 0) {
        for (j in n - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) 1 + dp[i + 1][j + 1] else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
    }
    val matchedB = BooleanArray(n)
    var i = 0
    var j = 0
    while (i < m && j < n) {
        when {
            a[i] == b[j] -> {
                matchedB[j] = true
                i++
                j++
            }
            dp[i + 1][j] >= dp[i][j + 1] -> i++
            else -> j++
        }
    }
    return buildAnnotatedString {
        for (k in 0 until n) {
            val tok = b[k]
            if (!matchedB[k] && tok.any { !it.isWhitespace() }) {
                withStyle(SpanStyle(background = highlightBg, fontWeight = FontWeight.SemiBold)) {
                    append(tok)
                }
            } else {
                append(tok)
            }
        }
    }
}

@Composable
internal fun AiWritingPanel(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val variants = state.aiSuggestions
    val hasOriginal = state.aiSourcePreview.isNotBlank()
    val showDiff = hasOriginal && state.aiActiveTool !in setOf(AiTask.CONTINUE.id, AiTask.SMART_REPLY.id, AiTask.TRANSLATE.id)
    // Страницы: [Исходный (если есть), Вариант 1..N, «+ Новый» (при наличии хотя бы 1 варианта)]
    val pageCount = when {
        state.aiBusy && variants.isEmpty() -> 1
        variants.isNotEmpty() -> (if (hasOriginal) 1 else 0) + variants.size + 1
        else -> 1
    }
    val firstVariantPage = if (hasOriginal && variants.isNotEmpty()) 1 else 0
    val pagerState = rememberPagerState(initialPage = firstVariantPage) { pageCount }
    var moreTriggeredForCount by remember { mutableIntStateOf(-1) }
    LaunchedEffect(variants.size, state.aiSelectedSuggestion, state.aiBusy) {
        if (!state.aiBusy && variants.isNotEmpty()) {
            moreTriggeredForCount = -1
            val targetPage = (if (hasOriginal) 1 else 0) + state.aiSelectedSuggestion.coerceIn(0, variants.lastIndex)
            if (pagerState.currentPage != targetPage) {
                pagerState.animateScrollToPage(targetPage)
            }
        }
    }
    LaunchedEffect(pagerState.currentPage, variants.size, state.aiBusy, state.aiError) {
        if (variants.isEmpty() || state.aiBusy) return@LaunchedEffect
        val variantOffset = if (hasOriginal) 1 else 0
        val newPage = variantOffset + variants.size
        when {
            pagerState.currentPage == newPage -> {
                if (state.aiError.isEmpty() && moreTriggeredForCount != variants.size) {
                    moreTriggeredForCount = variants.size
                    actions.aiTool("more")
                }
            }
            pagerState.currentPage >= variantOffset -> {
                moreTriggeredForCount = -1
                val sel = (pagerState.currentPage - variantOffset).coerceIn(0, variants.lastIndex)
                if (sel != state.aiSelectedSuggestion) actions.aiTool("select_variant:$sel")
            }
            else -> moreTriggeredForCount = -1
        }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Верхняя строка: слева ←, заголовок «Инструменты текста», справа Настройки (запрос) и Карандаш (экран генерации)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(palette.func).clickable { actions.aiTool("close") },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад"), tint = palette.onFunc, modifier = Modifier.size(20.dp))
            }
            Text(
                tr("Инструменты текста"),
                color = palette.onLetter,
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (state.aiCanUndo) {
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(palette.func).clickable { actions.aiTool("undo") },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, tr("Отменить"), tint = palette.onFunc, modifier = Modifier.size(18.dp))
                }
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(palette.func).clickable { actions.aiTool("prompt") },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Settings, tr("Своё указание"), tint = palette.onFunc, modifier = Modifier.size(18.dp))
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(palette.func).clickable { actions.aiTool("edit_screen") },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Edit, tr("Генерация текста"), tint = palette.onFunc, modifier = Modifier.size(18.dp))
            }
        }

        // Карточка сравнения / вариантов: слайд для просмотра исходного, предложенных и генерации нового варианта
        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = palette.letter
        ) {
            if (state.aiBusy && variants.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.CenterStart) {
                    AiSkeleton(palette, state.aiStatusLabel.ifBlank { tr("ИИ думает…") }, font)
                }
            } else if (variants.isEmpty()) {
                val emptyScroll = rememberScrollState()
                ScrollableTextWithBar(
                    modifier = Modifier.fillMaxSize().padding(14.dp),
                    scrollState = emptyScroll,
                    barColor = palette.onLetter
                ) {
                    when {
                        state.aiError.isNotEmpty() -> Text(
                            state.aiError,
                            color = MaterialTheme.colorScheme.error,
                            fontFamily = font,
                            fontSize = 14.sp
                        )
                        hasOriginal -> Text(
                            state.aiSourcePreview,
                            color = palette.onLetter.copy(alpha = 0.78f),
                            fontFamily = font,
                            fontSize = 15.sp,
                            lineHeight = 22.sp
                        )
                        else -> Text(
                            tr("Напишите текст, выберите стиль внизу или нажмите ✏️"),
                            color = palette.muted,
                            fontFamily = font,
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                val variantOffset = if (hasOriginal) 1 else 0
                val scope = rememberCoroutineScope()
                Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Компактные вкладки сравнения: Исходный | Вариант 1..N | + Новый
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasOriginal) {
                            val onOrig = pagerState.currentPage == 0
                            Surface(
                                onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                                shape = CircleShape,
                                color = if (onOrig) palette.accentSoft else palette.func
                            ) {
                                Text(
                                    tr("Исходный"),
                                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    color = if (onOrig) palette.onAccentSoft else palette.onFunc,
                                    fontFamily = font, fontWeight = FontWeight.SemiBold, fontSize = 11.sp
                                )
                            }
                        }
                        variants.forEachIndexed { i, _ ->
                            val pIdx = variantOffset + i
                            val active = pagerState.currentPage == pIdx
                            Surface(
                                onClick = { scope.launch { pagerState.animateScrollToPage(pIdx) } },
                                shape = CircleShape,
                                color = if (active) palette.accentSoft else palette.func
                            ) {
                                Text(
                                    if (variants.size == 1) tr("Вариант") else tr("Вариант {0}", i + 1),
                                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    color = if (active) palette.onAccentSoft else palette.onFunc,
                                    fontFamily = font, fontWeight = FontWeight.SemiBold, fontSize = 11.sp
                                )
                            }
                        }
                        val newIdx = variantOffset + variants.size
                        Surface(
                            onClick = { scope.launch { pagerState.animateScrollToPage(newIdx) } },
                            shape = CircleShape,
                            color = if (pagerState.currentPage == newIdx) palette.accentSoft else palette.func
                        ) {
                            Text(
                                "+ " + tr("Ещё"),
                                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                color = if (pagerState.currentPage == newIdx) palette.onAccentSoft else palette.onFunc,
                                fontFamily = font, fontWeight = FontWeight.SemiBold, fontSize = 11.sp
                            )
                        }
                    }

                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    ) { page ->
                        val newPage = variantOffset + variants.size
                        if (page == newPage) {
                            Box(Modifier.fillMaxSize().padding(4.dp), contentAlignment = Alignment.CenterStart) {
                                if (!state.aiBusy && state.aiError.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(state.aiError, color = MaterialTheme.colorScheme.error, fontFamily = font, fontSize = 14.sp)
                                        Surface(
                                            onClick = { actions.aiTool("more") },
                                            shape = CircleShape,
                                            color = palette.accent,
                                            contentColor = palette.onAccent
                                        ) {
                                            Text(tr("Повторить"), Modifier.padding(horizontal = 14.dp, vertical = 7.dp), fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                    }
                                } else {
                                    AiSkeleton(palette, tr("Генерирую новый вариант…"), font)
                                }
                            }
                        } else if (hasOriginal && page == 0) {
                            val origScroll = rememberScrollState()
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ScrollableTextWithBar(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    scrollState = origScroll,
                                    barColor = palette.onLetter
                                ) {
                                    Text(
                                        state.aiSourcePreview,
                                        color = palette.onLetter,
                                        fontFamily = font,
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    Surface(
                                        onClick = { actions.aiTool("use_original") },
                                        shape = CircleShape,
                                        color = palette.func,
                                        contentColor = palette.onFunc
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(Icons.Rounded.Check, null, tint = palette.onFunc, modifier = Modifier.size(16.dp))
                                            Text(tr("Оставить исходный"), color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        } else {
                            val vIdx = (page - variantOffset).coerceIn(0, variants.lastIndex)
                            val txt = variants[vIdx]
                            val rendered = remember(txt, state.aiSourcePreview, showDiff, palette.accent) {
                                if (showDiff) buildDiffAnnotatedText(state.aiSourcePreview, txt, palette.accent.copy(alpha = 0.28f))
                                else AnnotatedString(txt)
                            }
                            val variantScroll = remember(vIdx, txt) { ScrollState(0) }
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ScrollableTextWithBar(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    scrollState = variantScroll,
                                    barColor = palette.onLetter
                                ) {
                                    Text(
                                        rendered,
                                        color = palette.onLetter,
                                        fontFamily = font,
                                        fontSize = 15.sp,
                                        lineHeight = 22.sp
                                    )
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        tr("Свайп для сравнения и новых вариантов"),
                                        color = palette.muted,
                                        fontFamily = font,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Surface(
                                        onClick = {
                                            actions.aiTool("select_variant:$vIdx")
                                            actions.aiTool("apply")
                                        },
                                        shape = CircleShape,
                                        color = palette.accent,
                                        contentColor = palette.onAccent
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Rounded.Check, null, tint = palette.onAccent, modifier = Modifier.size(16.dp))
                                            Text(tr("Использовать"), color = palette.onAccent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Нижняя лента типов обработки (Proofread, Rephrase, Professional, …)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (task in AiTask.TOOLS) {
                val selected = state.aiActiveTool == task.id
                val busy = state.aiBusy && state.aiTask == task.id
                AiChip(task.icon, tr(task.title), busy, selected, palette, font) {
                    actions.aiTool(task.id)
                }
            }
        }
    }
}

@Composable
internal fun AiGenerateBar(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val genTypes = remember {
        listOf(
            AiTask.PROFESSIONAL, AiTask.CASUAL, AiTask.PROOFREAD, AiTask.REPHRASE,
            AiTask.CONCISE, AiTask.EMOTIVE, AiTask.ELABORATE, AiTask.CUSTOM
        )
    }
    Column(
        Modifier.fillMaxWidth().panelSurface(palette).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(palette.func).clickable { actions.togglePanel(ActivePanel.AI_WRITE) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад"), tint = palette.onFunc, modifier = Modifier.size(18.dp)) }
            Text(
                tr("Генерация текста"),
                color = palette.onLetter,
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                modifier = Modifier.weight(1f)
            )
            val canGen = state.aiGeneratePrompt.isNotBlank() || state.aiSourcePreview.isNotBlank()
            Surface(
                onClick = { if (canGen) actions.aiTool("generate") },
                shape = CircleShape,
                color = if (canGen) palette.accent else palette.func
            ) {
                Text(
                    tr("Создать"),
                    Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    color = if (canGen) palette.onAccent else palette.muted,
                    fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = palette.letter,
            modifier = Modifier.fillMaxWidth()
        ) {
            PromptCursorText(
                value = state.aiGeneratePrompt,
                placeholder = tr("Введите текст или тему для генерации…"),
                textColor = palette.onLetter,
                placeholderColor = palette.muted,
                cursorColor = palette.accent,
                font = font,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp)
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (t in genTypes) {
                val sel = state.aiGenerateType == t.id
                AiChip(t.icon, tr(t.title), false, sel, palette, font) {
                    actions.aiTool("generate_type:${t.id}")
                }
            }
        }
    }
}

@Composable
internal fun AiGeneratePanel(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val genTypes = remember {
        listOf(
            AiTask.PROFESSIONAL, AiTask.CASUAL, AiTask.PROOFREAD, AiTask.REPHRASE,
            AiTask.CONCISE, AiTask.EMOTIVE, AiTask.ELABORATE, AiTask.CUSTOM
        )
    }
    val variants = state.aiSuggestions
    val idx = state.aiSelectedSuggestion.coerceIn(0, (variants.size - 1).coerceAtLeast(0))
    val activeText = variants.getOrNull(idx).orEmpty()

    Column(
        Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(palette.func).clickable { actions.togglePanel(ActivePanel.AI_WRITE) },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Назад"), tint = palette.onFunc, modifier = Modifier.size(20.dp)) }
            Text(
                tr("Генерация текста"),
                color = palette.onLetter,
                fontFamily = font,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = { actions.aiTool("generate") },
                shape = CircleShape,
                color = palette.accent
            ) {
                Text(
                    tr("Создать"),
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    color = palette.onAccent,
                    fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp
                )
            }
        }

        // Поле ввода запроса — нажатие возвращает клавиатуру для редактирования
        Surface(
            onClick = { actions.aiTool("generate_edit") },
            shape = RoundedCornerShape(16.dp),
            color = palette.func,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    if (state.aiGeneratePrompt.isEmpty()) tr("Нажмите, чтобы ввести запрос…") else state.aiGeneratePrompt,
                    color = if (state.aiGeneratePrompt.isEmpty()) palette.muted else palette.onFunc,
                    fontFamily = font,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Rounded.Edit, tr("Изменить"), tint = palette.onFunc, modifier = Modifier.size(17.dp))
            }
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (t in genTypes) {
                val sel = state.aiGenerateType == t.id
                AiChip(t.icon, tr(t.title), false, sel, palette, font) {
                    actions.aiTool("generate_type:${t.id}")
                }
            }
        }

        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = palette.letter
        ) {
            val genScroll = remember(idx, activeText) { ScrollState(0) }
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScrollableTextWithBar(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    scrollState = genScroll,
                    barColor = palette.onLetter
                ) {
                    when {
                        state.aiBusy -> AiSkeleton(palette, state.aiStatusLabel.ifBlank { tr("ИИ думает…") }, font)
                        activeText.isNotEmpty() -> Text(activeText, color = palette.onLetter, fontFamily = font, fontSize = 15.sp, lineHeight = 22.sp)
                        state.aiError.isNotEmpty() -> Text(state.aiError, color = MaterialTheme.colorScheme.error, fontFamily = font, fontSize = 14.sp)
                        else -> Text(tr("Выберите стиль и нажмите «Создать»"), color = palette.muted, fontFamily = font, fontSize = 14.sp)
                    }
                }
                if (activeText.isNotEmpty() && !state.aiBusy) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (variants.size > 1) {
                                Surface(shape = CircleShape, color = palette.func) {
                                    Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(26.dp).clip(CircleShape).clickable { actions.aiTool("prev_variant") }, contentAlignment = Alignment.Center) {
                                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, tint = palette.onFunc, modifier = Modifier.size(18.dp))
                                        }
                                        Text("${idx + 1}/${variants.size}", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                        Box(Modifier.size(26.dp).clip(CircleShape).clickable { actions.aiTool("next_variant") }, contentAlignment = Alignment.Center) {
                                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = palette.onFunc, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                            Box(Modifier.size(34.dp).clip(CircleShape).background(palette.func).clickable { actions.aiTool("more") }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Refresh, tr("Ещё вариант"), tint = palette.onFunc, modifier = Modifier.size(18.dp))
                            }
                        }
                        Surface(
                            onClick = { actions.aiTool("apply") },
                            shape = CircleShape,
                            color = palette.accent,
                            contentColor = palette.onAccent
                        ) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Check, null, tint = palette.onAccent, modifier = Modifier.size(16.dp))
                                Text(tr("Использовать"), color = palette.onAccent, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AiWriteBar(state: KeyboardState, actions: KeyboardActions, palette: KeyPalette, font: FontFamily) {
    val stage = when {
        state.panel == ActivePanel.AI_PROMPT -> AiBarStage.PROMPT
        state.aiReplyChoices.isNotEmpty() -> AiBarStage.REPLIES
        else -> AiBarStage.TOOLS
    }
    AnimatedContent(
        targetState = stage,
        transitionSpec = {
            (fadeIn(tween(170)) +
                slideInVertically(spring(dampingRatio = 0.72f, stiffness = 460f)) { it / 3 } +
                scaleIn(spring(dampingRatio = 0.72f, stiffness = 460f), initialScale = 0.94f)) togetherWith
                (fadeOut(tween(110)) + slideOutVertically(tween(110)) { -it / 4 })
        },
        label = "aiWriteBarStage"
    ) { cur ->
        when (cur) {
            AiBarStage.PROMPT -> {
                val prompt = state.aiPrompt
                Row(
                    Modifier.fillMaxWidth().panelSurface(palette).padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(palette.func).clickable { actions.togglePanel(ActivePanel.AI_WRITE) },
                        contentAlignment = Alignment.Center
                    ) { Text("←", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
                    PromptCursorText(
                        value = prompt,
                        placeholder = tr("Что сделать? Например: «ответь вежливо», «переведи на английский»"),
                        textColor = palette.onLetter,
                        placeholderColor = palette.muted,
                        cursorColor = palette.accent,
                        font = font,
                        modifier = Modifier.weight(1f)
                    )
                    val ready = prompt.isNotBlank()
                    val bg by animateColorAsState(if (ready) palette.accent else palette.func, tween(180), label = "aiSend")
                    val sendScale by animateFloatAsState(
                        targetValue = if (ready) 1f else 0.92f,
                        animationSpec = spring(dampingRatio = 0.62f, stiffness = 500f),
                        label = "aiSendScale"
                    )
                    Box(
                        Modifier
                            .size(40.dp)
                            .graphicsLayer { scaleX = sendScale; scaleY = sendScale }
                            .clip(CircleShape)
                            .background(bg)
                            .clickable(enabled = ready) { actions.aiTool("send") },
                        contentAlignment = Alignment.Center
                    ) { Text("↑", color = if (ready) palette.onAccent else palette.muted, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp) }
                }
            }
            AiBarStage.REPLIES -> {
                Row(
                    Modifier.fillMaxWidth().panelSurface(palette).horizontalScroll(rememberScrollState()).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(palette.func).clickable { actions.aiTool("reply_close") },
                        contentAlignment = Alignment.Center
                    ) { Text("✕", color = palette.onFunc, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                    state.aiReplyChoices.forEachIndexed { idx, reply ->
                        val interaction = remember { MutableInteractionSource() }
                        val pressed by interaction.collectIsPressedAsState()
                        val sc by animateFloatAsState(if (pressed) 0.94f else 1f, spring(0.58f, 650f), label = "replySc")
                        val corner by animateDpAsState(if (pressed) 12.dp else 18.dp, spring(0.62f, 650f), label = "replyCr")
                        Row(
                            Modifier
                                .widthIn(max = 260.dp)
                                .graphicsLayer { scaleX = sc; scaleY = sc }
                                .clip(RoundedCornerShape(corner))
                                .background(if (idx == 0) palette.accent else palette.letter)
                                .clickable(interactionSource = interaction, indication = null) { actions.aiTool("reply:$idx") }
                                .padding(horizontal = 13.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                reply,
                                color = if (idx == 0) palette.onAccent else palette.onLetter,
                                fontFamily = font,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            AiBarStage.TOOLS -> {
                Row(
                    Modifier.fillMaxWidth().panelSurface(palette).horizontalScroll(rememberScrollState()).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnimatedVisibility(
                        visible = state.aiCanUndo,
                        enter = fadeIn(tween(150)) + expandHorizontally(spring(0.72f, 460f)) + scaleIn(spring(0.70f, 460f), initialScale = 0.84f),
                        exit = fadeOut(tween(110)) + shrinkHorizontally(tween(140))
                    ) {
                        AiChip("↶", tr("Отменить"), false, true, palette, font) { actions.aiTool("undo") }
                    }
                    for (task in AiTask.TOOLS) {
                        AiChip(task.icon, tr(task.title), state.aiTask == task.id, task == AiTask.PROOFREAD, palette, font) { actions.aiTool(task.id) }
                    }
                    AiChip(AiTask.CUSTOM.icon, tr(AiTask.CUSTOM.title), false, false, palette, font) { actions.aiTool("prompt") }
                }
            }
        }
    }
}

@Composable
private fun AiChip(icon: String, title: String, busy: Boolean, accent: Boolean, palette: KeyPalette, font: FontFamily, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pulse = if (busy) {
        rememberInfiniteTransition(label = "aiChip").animateFloat(0.68f, 1f, infiniteRepeatable(tween(480, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "aiChipA").value
    } else 1f
    val chipScale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.93f
            busy -> 0.98f + 0.04f * pulse
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 620f),
        label = "aiChipScale"
    )
    val corner by animateDpAsState(
        targetValue = if (pressed) 11.dp else 20.dp,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 650f),
        label = "aiChipCorner"
    )
    val bg by animateColorAsState(if (accent || busy) palette.accent else palette.func, tween(180), label = "aiChipBg")
    val fg by animateColorAsState(if (accent || busy) palette.onAccent else palette.onFunc, tween(180), label = "aiChipFg")
    Row(
        Modifier
            .graphicsLayer { scaleX = chipScale; scaleY = chipScale }
            .clip(RoundedCornerShape(corner))
            .background(bg.copy(alpha = bg.alpha * pulse))
            .clickable(interactionSource = interaction, indication = null, enabled = !busy, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(icon, fontSize = 14.sp, color = fg)
        Text(if (busy) tr("ИИ думает…") else title, color = fg, fontFamily = font, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 1)
    }
}
