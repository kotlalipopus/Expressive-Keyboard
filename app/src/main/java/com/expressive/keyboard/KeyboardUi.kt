@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.text.ExperimentalTextApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class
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
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.zIndex
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.composed
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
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
import kotlinx.coroutines.CoroutineStart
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
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
// 8. UI КЛАВИАТУРЫ (MATERIAL 3 EXPRESSIVE ПО МАКЕТУ)
// ============================================================================

internal val LocalThemeCustomFont = staticCompositionLocalOf<FontFamily?> { null }
internal val LocalKeyboardIsolated = staticCompositionLocalOf { false }
internal val LocalStudioBounds = staticCompositionLocalOf<StudioBoundsRegistry?> { null }
internal val LocalOpenReveal = staticCompositionLocalOf<Pair<String, State<Float>>?> { null }

internal fun resolveOpenAnimMode(mode: String): String = when (mode) {
    "NONE", "SPRING", "DOMINO", "RIPPLE", "CASCADE", "CURTAIN", "ORIGAMI", "MATRIX" -> mode
    "WAVE" -> "DOMINO"
    "CENTER" -> "RIPPLE"
    "UNFOLD" -> "ORIGAMI"
    "RISE", "POP", "FADE" -> "SPRING"
    else -> "NONE"
}

internal fun expressiveOvershoot(t: Float, tension: Float = 1.6f): Float {
    val x = t.coerceIn(0f, 1f) - 1f
    return x * x * ((tension + 1f) * x + tension) + 1f
}

internal fun openAnimUsesPerKey(mode: String): Boolean = when (mode) {
    "SPRING", "DOMINO", "RIPPLE", "CASCADE", "CURTAIN", "MATRIX" -> true
    else -> false
}

internal fun androidx.compose.ui.graphics.GraphicsLayerScope.applyOpenSurfaceLayer(
    mode: String,
    spatial: Float,
    alphaVal: Float,
    floating: Boolean,
    densityScale: Float
) {
    val a = alphaVal.coerceIn(0f, 1f)
    alpha = a
    when (mode) {
        "SPRING" -> {
            transformOrigin = if (floating) TransformOrigin(0.5f, 0.5f) else TransformOrigin(0.5f, 1f)
            val lift = (if (floating) 54.dp else 110.dp).toPx()
            translationY = (1f - spatial) * lift
            scaleX = 0.88f + 0.12f * spatial
            scaleY = 0.68f + 0.32f * spatial
        }
        "ORIGAMI" -> {
            transformOrigin = if (floating) TransformOrigin(0.5f, 0.5f) else TransformOrigin(0.5f, 1f)
            cameraDistance = 14f * densityScale
            rotationX = (1f - spatial) * 72f
            translationY = (1f - spatial) * 80.dp.toPx()
            scaleX = 0.86f + 0.14f * spatial
            scaleY = 0.42f + 0.58f * spatial
        }
        "DOMINO", "RIPPLE", "CASCADE", "CURTAIN", "MATRIX" -> {
            translationY = (1f - spatial) * 18.dp.toPx()
        }
    }
}

internal fun androidx.compose.ui.graphics.GraphicsLayerScope.applyOpenKeyLayer(
    mode: String,
    t: Float,
    rowNorm: Float,
    colNorm: Float,
    colIndex: Int,
    densityScale: Float
) {
    if (t >= 0.999f) return
    when (mode) {
        "SPRING" -> {
            val start = 0.04f + 0.24f * (1f - rowNorm)
            val raw = ((t - start) / 0.56f).coerceIn(0f, 1f)
            val p = expressiveOvershoot(raw, 1.7f)
            val rem = 1f - p
            alpha = (raw / 0.25f).coerceIn(0f, 1f)
            translationY = 26.dp.toPx() * rem
            val sc = 0.82f + 0.18f * p
            scaleX = sc; scaleY = sc
        }
        "DOMINO" -> {
            val start = 0.02f + 0.24f * rowNorm + 0.24f * colNorm
            val raw = ((t - start) / 0.48f).coerceIn(0f, 1f)
            val p = expressiveOvershoot(raw, 1.3f)
            val rem = 1f - p
            cameraDistance = 12f * densityScale
            alpha = (raw / 0.28f).coerceIn(0f, 1f)
            rotationX = -82f * rem
            rotationY = 26f * rem
            val sc = 0.55f + 0.45f * p
            scaleX = sc; scaleY = sc
        }
        "RIPPLE" -> {
            val dx = colNorm * 2f - 1f
            val dy = rowNorm * 2f - 1f
            val dist = (sqrt(dx * dx + dy * dy) / 1.42f).coerceIn(0f, 1f)
            val start = 0.02f + 0.40f * dist
            val raw = ((t - start) / 0.48f).coerceIn(0f, 1f)
            val p = expressiveOvershoot(raw, 1.9f)
            val rem = 1f - p
            alpha = (raw / 0.25f).coerceIn(0f, 1f)
            translationX = -dx * 42.dp.toPx() * rem
            translationY = -dy * 30.dp.toPx() * rem
            rotationZ = dx * 12f * rem
            val sc = 0.24f + 0.76f * p
            scaleX = sc; scaleY = sc
        }
        "CASCADE" -> {
            val start = 0.02f + 0.40f * (1f - rowNorm) + 0.06f * colNorm
            val raw = ((t - start) / 0.48f).coerceIn(0f, 1f)
            val p = expressiveOvershoot(raw, 1.5f)
            val rem = 1f - p
            cameraDistance = 14f * densityScale
            alpha = (raw / 0.30f).coerceIn(0f, 1f)
            translationY = 66.dp.toPx() * rem
            rotationX = 48f * rem
            scaleX = 0.72f + 0.28f * p
            scaleY = 0.65f + 0.35f * p
        }
        "CURTAIN" -> {
            val side = if (colNorm < 0.5f) -1f else 1f
            val edgeDist = if (colNorm < 0.5f) colNorm * 2f else (1f - colNorm) * 2f
            val start = 0.02f + 0.28f * edgeDist + 0.14f * rowNorm
            val raw = ((t - start) / 0.48f).coerceIn(0f, 1f)
            val p = expressiveOvershoot(raw, 1.4f)
            val rem = 1f - p
            alpha = (raw / 0.28f).coerceIn(0f, 1f)
            translationX = side * 90.dp.toPx() * rem
            rotationZ = side * 14f * rem
            scaleX = 0.68f + 0.32f * p
            scaleY = 0.75f + 0.25f * p
        }
        "MATRIX" -> {
            val colPhase = ((colIndex * 7 + 3) % 10) / 10f
            val start = 0.02f + 0.32f * colPhase + 0.16f * rowNorm
            val raw = ((t - start) / 0.46f).coerceIn(0f, 1f)
            val p = expressiveOvershoot(raw, 1.6f)
            val rem = 1f - p
            alpha = (raw / 0.25f).coerceIn(0f, 1f)
            translationY = -56.dp.toPx() * rem
            val sc = 0.55f + 0.45f * p
            scaleX = sc; scaleY = sc
        }
    }
}

data class StudioKeyCoord(
    val key: KeyModel,
    val label: String,
    val rowIndex: Int,
    val holder: CoordsHolder
)

@Stable
class StudioBoundsRegistry {
    val keys = mutableStateListOf<StudioKeyCoord>()
    val leftButton = CoordsHolder()
    val rightButton = CoordsHolder()
    val chips = CoordsHolder()
    val panel = CoordsHolder()
    val layer = CoordsHolder()
    var popupRect by mutableStateOf<Rect?>(null)

    fun registerKey(coord: StudioKeyCoord) {
        keys.removeAll { it.holder === coord.holder }
        keys.add(coord)
    }

    fun unregisterKey(holder: CoordsHolder) {
        keys.removeAll { it.holder === holder }
    }
}

private fun DrawScope.drawStudioAtmosphericBackdrop(dark: Boolean) {
    drawRect(
        Brush.linearGradient(
            colors = if (dark) listOf(Color(0xFF1E2433), Color(0xFF121620), Color(0xFF231B2E))
            else listOf(Color(0xFFDCE4F4), Color(0xFFEDF1F8), Color(0xFFE6DCF2)),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        )
    )
    val c1 = Offset(size.width * 0.22f, size.height * 0.25f)
    val r1 = max(size.width, size.height) * 0.55f
    drawCircle(
        Brush.radialGradient(
            colors = listOf(
                if (dark) Color(0x555E82F6) else Color(0x667B9CFF),
                Color.Transparent
            ),
            center = c1,
            radius = r1
        ),
        radius = r1,
        center = c1
    )
    val c2 = Offset(size.width * 0.80f, size.height * 0.78f)
    val r2 = max(size.width, size.height) * 0.50f
    drawCircle(
        Brush.radialGradient(
            colors = listOf(
                if (dark) Color(0x48C268E8) else Color(0x55D48EF2),
                Color.Transparent
            ),
            center = c2,
            radius = r2
        ),
        radius = r2,
        center = c2
    )
}

/** onBackground(цвет, прозрачная навигация) — фон под системной панелью навигации. */
@Composable
fun KeyboardRoot(
    state: KeyboardState,
    actions: KeyboardActions,
    voice: VoiceInput,
    onBackground: (Color, Boolean) -> Unit = { _, _ -> },
    onWindowBlur: (Int, Color, Float) -> Unit = { _, _, _ -> },
    /** Плавающая клавиатура: её границы в окне (только там окно ловит касания); null — обычная, внизу. */
    onFloatBounds: (android.graphics.Rect?) -> Unit = {},
    onModBounds: (android.graphics.Rect?, android.graphics.Rect?) -> Unit = { _, _ -> },
    embedded: Boolean = false,
    settingsOverride: KeyboardSettings? = null,
    skinOverride: KeyboardSkin? = null,
    themeImageOverride: ImageBitmap? = null,
    themeFontOverride: FontFamily? = null,
    darkModeOverride: Boolean? = null,
    popupController: PopupController? = null,
    glideController: GlideController? = null,
    studioBounds: StudioBoundsRegistry? = null,
    overlayContent: (@Composable BoxScope.(LayoutCoordinates?, IntSize) -> Unit)? = null
) {
    val context = LocalContext.current
    val prefs by KeyboardPrefs.observe()
    val systemDark = isSystemInDarkTheme()
    val baseRaw = if (embedded) (settingsOverride ?: prefs) else remember(prefs, PowerState.saver) { prefs.forPower(PowerState.saver) }
    val dark = darkModeOverride ?: when (baseRaw.themeMode) {
        "DARK", "AMOLED" -> true
        "LIGHT" -> false
        else -> systemDark
    }
    val raw = if (embedded) {
        remember(baseRaw, dark) {
            baseRaw.copy(
                themeMode = if (dark) "DARK" else "LIGHT",
                floating = false,
                oneHanded = "OFF",
                keyboardWidth = 1f,
                windowBlur = "OFF",
                bgTransparency = 0f,
                bottomOffsetDp = 0f,
                bgImageVersion = 0L,
                bgIsVideo = false,
                dynamicShadows = false
            )
        }
    } else baseRaw
    val activePlugins = if (embedded) emptyList() else PluginRepository.active
    val scriptSkin = if (embedded) null else ScriptHost.skinOverride
    // тема с её настройками и в акцентном цвете пользователя; пересчёт — только когда что-то из этого меняется
    val skin = if (embedded) skinOverride else remember(
        activePlugins, scriptSkin, raw.skinPlugin, raw.skinOptions, raw.userAccent, raw.colorAccentText,
        raw.keyOpacity, raw.liquidGlass, raw.fontStyleExplicit, raw.cornerRadiusUser, raw.cornerRadiusDp,
        raw.colorBackground, raw.colorKey, raw.colorKeyText, raw.colorFunc, raw.colorFuncText, dark
    ) {
        PluginRepository.resolvedSkin(raw, dark)
    }
    val activeSkinPlugin = if (embedded) null else remember(raw.skinPlugin, PluginRepository.plugins, activePlugins) {
        PluginRepository.skinPlugin(raw)
    }
    val themeCustomFont by produceState<FontFamily?>(
        if (embedded) themeFontOverride else null,
        embedded,
        themeFontOverride,
        activeSkinPlugin?.id,
        activeSkinPlugin?.files,
        skin?.customFont
    ) {
        if (embedded) {
            value = themeFontOverride
            return@produceState
        }
        val asset = skin?.customFont
        val p = activeSkinPlugin
        value = if (asset != null && p != null) {
            withContext(Dispatchers.IO) { ThemeAssets.decodeFont(context, p.id, p.files, asset) }
        } else null
    }
    val themeBgImage by produceState<ImageBitmap?>(
        if (embedded) themeImageOverride else null,
        embedded,
        themeImageOverride,
        activeSkinPlugin?.id,
        activeSkinPlugin?.files,
        skin?.image?.asset,
        skin?.image?.blur
    ) {
        if (embedded) {
            val blur = skin?.image?.blur ?: 0f
            value = if (themeImageOverride != null && blur > 0.5f) {
                withContext(Dispatchers.Default) { blurThemeImage(themeImageOverride, blur) }
            } else themeImageOverride
            return@produceState
        }
        val img = skin?.image
        val p = activeSkinPlugin
        value = if (img != null && p != null) {
            withContext(Dispatchers.Default) {
                val decoded = ThemeAssets.decodeImage(context, p.id, p.files, img.asset)
                if (decoded != null && img.blur > 0.5f) blurThemeImage(decoded, img.blur) else decoded
            }
        } else null
    }
    val configuration = LocalConfiguration.current
    val modScreen = if (embedded) null else ScriptHost.modScreen
    val landscape = if (embedded) false else configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val floating = if (embedded) false else raw.floating
    val settings = remember(raw, skin, landscape, configuration.screenHeightDp) {
        val s0 = skin?.applyColors(raw) ?: raw
        val s = if (landscape) s0.forLandscape(configuration.screenHeightDp) else s0
        // плавающая — компактнее: клавиши ниже, без режима одной руки и своей ширины (ширину задаёт окно)
        if (s.floating) s.copy(
            bottomOffsetDp = min(s.bottomOffsetDp, 4f),
            oneHanded = "OFF", keyboardWidth = 1f
        ) else s
    }
    val rootContent: @Composable () -> Unit = {
    ExpressiveTheme(settings) {
        val palette = rememberKeyPalette(settings)
        val baseFont = LocalKeyFont.current
        val font = remember(skin, baseFont, themeCustomFont) { skin?.fontFamily(baseFont, themeCustomFont) ?: baseFont }
        val video = !embedded && settings.hasBackgroundVideo
        val image = if (!embedded && settings.hasBackgroundImage && (!video || skin?.usesGlass == true)) {
            rememberBackgroundBitmap(settings.bgImageVersion, video)
        } else null
        val hasMedia = video || image != null
        val density = LocalDensity.current
        SideEffect { PatternTiles.density = density.density }
        val backdrop = remember { Backdrop() }
        var rootSize by remember { mutableStateOf(IntSize.Zero) }
        // настоящее стекло: окно клавиатуры размывает приложение под собой (Android 12+, если система разрешает)
        val blurSupported = if (embedded) false else rememberWindowBlurSupported()
        // размытие: как в оформлении, или включено/выключено для любой темы
        val wantBlur = if (embedded) null else when (settings.windowBlur) {
            "ON" -> settings.windowBlurDp
            "OFF" -> null
            else -> skin?.windowBlur?.let { if (raw.windowBlurDp != 32f) raw.windowBlurDp else it }
        }
        // размытие окна плавающей клавиатуре не подходит: окно во весь экран, размылось бы всё приложение
        val blurDp = if (embedded) null else wantBlur?.takeIf { it > 0f && blurSupported && !hasMedia && !floating && modScreen == null }
        // дымка поверх размытия: у темы своя, иначе — полупрозрачный фон клавиатуры
        val blurTint0 = skin?.blurTint ?: palette.background.copy(alpha = if (palette.background.luminance() < 0.5f) 0.62f else 0.55f)
        // прозрачный фон: сквозь клавиатуру видно приложение, остаются только клавиши
        val bgAlpha = if (embedded) 1f else 1f - settings.bgTransparency
        val blurTint = blurTint0.copy(alpha = blurTint0.alpha * bgAlpha)
        val hostView = LocalView.current
        var belowViewPx by remember(hostView) { mutableIntStateOf(0) }
        if (!embedded) {
            DisposableEffect(hostView) {
                fun updateBelow() {
                    val rootH = hostView.rootView.height
                    val viewH = hostView.height
                    if (rootH > 0 && viewH > 0) {
                        var top = hostView.top
                        var p = hostView.parent
                        while (p is View && p !== hostView.rootView) {
                            top += p.top
                            p = p.parent
                        }
                        val gapPx = (rootH - (top + viewH)).coerceAtLeast(0)
                        if (gapPx <= rootH / 2 && gapPx != belowViewPx) belowViewPx = gapPx
                    }
                }
                updateBelow()
                val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBelow() }
                hostView.addOnLayoutChangeListener(listener)
                hostView.rootView.addOnLayoutChangeListener(listener)
                onDispose {
                    hostView.removeOnLayoutChangeListener(listener)
                    hostView.rootView.removeOnLayoutChangeListener(listener)
                }
            }
        }
        val navigation = WindowInsets.navigationBars.union(WindowInsets.tappableElement).union(WindowInsets.captionBar)
        val safeEdges = WindowInsets.displayCutout.union(navigation)
        val baseGap = if (settings.landscape) 4.dp else 8.dp
        val effectiveNavBottom = if (embedded) 0.dp else with(density) {
            val rawNav = maxOf(
                WindowInsets.navigationBars.getBottom(this),
                WindowInsets.captionBar.getBottom(this),
                WindowInsets.tappableElement.getBottom(this)
            )
            if (floating) 0.dp else (rawNav - belowViewPx).coerceAtLeast(0).toDp()
        }
        val (bottom, screenBottomGap) = if (embedded) {
            0.dp to 6.dp
        } else with(density) {
            if (floating) {
                0.dp to baseGap
            } else {
                val rawCutout = WindowInsets.displayCutout.getBottom(this)
                val effectiveCutout = (rawCutout - belowViewPx).coerceAtLeast(0).toDp()
                // Ограничиваем минимум только вырезом экрана, чтобы ползунок «Отступ снизу» реально уменьшал нижнюю полосу до минимума
                val safeFloor = effectiveCutout
                val totalBottom = (effectiveNavBottom + baseGap + settings.bottomOffsetDp.dp).coerceAtLeast(safeFloor)
                val outer = (totalBottom - baseGap).coerceAtLeast(safeFloor)
                outer to (totalBottom - outer).coerceAtLeast(0.dp)
            }
        }
        val overlapsNavigation = !embedded && !floating && bottom < effectiveNavBottom
        val decorated = hasMedia || skin?.hasBackground == true || blurDp != null || bgAlpha < 0.99f || floating
        val transparentNavigation = decorated || overlapsNavigation
        if (!embedded) {
            LaunchedEffect(palette.background, transparentNavigation) {
                onBackground(palette.background, transparentNavigation)
            }
        }
        val hasToolbarItems = rememberHasToolbarItems(settings)
        val showHeaderBar by remember(state, settings, hasToolbarItems, voice) {
            derivedStateOf { shouldShowHeaderBar(state, settings, hasToolbarItems, voice) }
        }
        val hasTopBar = showHeaderBar ||
            (settings.editBar && !settings.landscape) ||
            (settings.pinnedTools && hasToolbarItems && state.panel == ActivePanel.KEYBOARD && !state.toolbarOpen)
        val corner = when {
            embedded -> skin?.corner ?: 24f
            floating -> min(skin?.corner ?: 24f, 24f)
            hasTopBar -> skin?.corner ?: 28f
            settings.roundTopWithoutHeader -> min(skin?.corner ?: 24f, 24f)
            else -> 0f
        }
        if (!embedded) {
            LaunchedEffect(blurDp, blurTint, corner) {
                onWindowBlur(if (blurDp == null) 0 else with(density) { blurDp.dp.roundToPx() }, blurTint, corner)
            }
        }
        // подложку для стекла считаем в фоне и только когда меняется именно фон/размер (а не радиус или цвет клавиш в редакторе тем)
        val backdropKey = remember(skin, image, themeBgImage, palette.background, settings.bgDim, settings.photoFrame, rootSize, blurDp) {
            if (skin == null || !skin.usesGlass) null
            else listOf(
                skin.background, skin.image, skin.orbs, skin.grain, skin.windowBlur, skin.usesLiquid,
                image, themeBgImage, palette.background, settings.bgDim, settings.photoFrame, rootSize, blurDp
            )
        }
        LaunchedEffect(backdropKey) {
            val needsBackdrop = skin != null && skin.usesGlass && (blurDp == null || (skin.usesLiquid && Build.VERSION.SDK_INT >= 33))
            backdrop.overWindowBlur = blurDp != null
            if (skin == null || !needsBackdrop || rootSize.width == 0 || rootSize.height == 0) {
                backdrop.bitmap = null
                return@LaunchedEffect
            }
            // окно раскладывается за несколько кадров: пауза не даёт перерисовывать подложку на каждый промежуточный размер
            delay(if (embedded) 110L else 50L)
            val (bmp, s) = withContext(Dispatchers.Default) {
                renderBackdrop(rootSize.width, rootSize.height, density, skin, palette.background, image, settings.photoFrame, settings.bgDim, themeBgImage)
            }
            backdrop.scale = s
            backdrop.bitmap = bmp
        }
        val openMode = if (embedded) "NONE" else resolveOpenAnimMode(settings.animOpen)
        val openAnimOn = openMode != "NONE"
        val openSpatial = remember { Animatable(1f) }
        val openAlpha = remember { Animatable(1f) }
        val openReveal = remember { Animatable(1f) }
        var openAnimActive by remember(openAnimOn) { mutableStateOf(false) }
        var lastPlayedOpenGen by remember { mutableIntStateOf(-1) }
        LaunchedEffect(state.windowVisible, state.openGeneration, openMode, settings.panelAnimSpeed) {
            if (!openAnimOn || !state.windowVisible || state.openGeneration == lastPlayedOpenGen) {
                // Пока окно скрыто или при повторном показе без смены поколения не паркуем альфу в 0f:
                // если система покажет окно чуть раньше/без onWindowShown, клавиатура не станет невидимой.
                openAnimActive = false
                openSpatial.snapTo(1f)
                openAlpha.snapTo(1f)
                openReveal.snapTo(1f)
            } else {
                lastPlayedOpenGen = state.openGeneration
                openAnimActive = true
                try {
                    val spd = settings.panelAnimSpeed.coerceIn(0.5f, 2f)
                    openSpatial.snapTo(0f)
                    openAlpha.snapTo(0f)
                    openReveal.snapTo(0f)
                    androidx.compose.runtime.withFrameNanos {}
                    delay((32f / spd).roundToInt().coerceIn(16, 48).toLong())
                    val alphaMs = when (openMode) {
                        "ORIGAMI", "SPRING" -> (160f / spd).roundToInt().coerceAtLeast(70)
                        else -> (130f / spd).roundToInt().coerceAtLeast(60)
                    }
                    kotlinx.coroutines.coroutineScope {
                        launch {
                            openAlpha.animateTo(1f, tween(alphaMs, easing = LinearOutSlowInEasing))
                        }
                        if (openAnimUsesPerKey(openMode)) {
                            val revealMs = when (openMode) {
                                "SPRING" -> (520f / spd).roundToInt().coerceIn(220, 950)
                                "DOMINO", "RIPPLE" -> (580f / spd).roundToInt().coerceIn(240, 1050)
                                "CASCADE", "CURTAIN", "MATRIX" -> (540f / spd).roundToInt().coerceIn(220, 1000)
                                else -> (520f / spd).roundToInt().coerceIn(220, 950)
                            }
                            launch {
                                openReveal.animateTo(1f, tween(revealMs, easing = LinearEasing))
                            }
                            val spatialSpec: AnimationSpec<Float> = if (openMode == "SPRING") {
                                spring(dampingRatio = 0.48f, stiffness = 260f * spd * spd)
                            } else {
                                spring(dampingRatio = 0.80f, stiffness = 340f * spd * spd)
                            }
                            openSpatial.animateTo(1f, spatialSpec)
                        } else {
                            openReveal.snapTo(1f)
                            val spatialSpec: AnimationSpec<Float> = when (openMode) {
                                "ORIGAMI" -> spring(dampingRatio = 0.56f, stiffness = 230f * spd * spd)
                                else -> spring(dampingRatio = 0.52f, stiffness = 260f * spd * spd)
                            }
                            openSpatial.animateTo(1f, spatialSpec)
                        }
                    }
                } finally {
                    // При отмене анимации не оставляем openTransform активным на alpha = 0f.
                    openAnimActive = false
                }
            }
        }
        val openTransform: Modifier = if (!openAnimOn || !openAnimActive) Modifier else Modifier.graphicsLayer {
            applyOpenSurfaceLayer(
                mode = openMode,
                spatial = openSpatial.value,
                alphaVal = openAlpha.value,
                floating = floating,
                densityScale = density.density
            )
        }
        val animateOnSurface = openAnimOn && openAnimActive && !floating && blurDp == null
        val animateOnContent = openAnimOn && openAnimActive && (floating || blurDp != null)
        val openRevealPair = remember(openMode, openReveal, openAnimActive) {
            if (openAnimActive && openAnimUsesPerKey(openMode)) openMode to openReveal.asState() else null
        }
        CompositionLocalProvider(
            LocalKeyFont provides font,
            LocalThemeCustomFont provides themeCustomFont,
            LocalSkin provides skin,
            LocalBackdrop provides backdrop,
            LocalOpenReveal provides openRevealPair
        ) {
          val renderKeyboardSurface: @Composable (Float) -> Unit = { keyHeight ->
            Surface(
                modifier = Modifier.fillMaxWidth().then(if (animateOnSurface) openTransform else Modifier),
                shape = when {
                    embedded -> RoundedCornerShape(corner.dp)
                    floating -> RectangleShape
                    else -> RoundedCornerShape(topStart = corner.dp, topEnd = corner.dp)
                },
                // при размытии окна фон рисует само окно (дымка поверх размытия)
                // размытие просили, но система его не даёт — фон «матовый»: почти непрозрачный, а не прозрачный
                color = if (blurDp != null) Color.Transparent
                else palette.background.copy(alpha = palette.background.alpha * if (wantBlur != null && wantBlur > 0f && !hasMedia) max(bgAlpha, 0.92f) else bgAlpha)
            ) {
                Box(
                    Modifier.fillMaxWidth().onGloballyPositioned {
                        backdrop.coords = it
                        if (it.size != rootSize) rootSize = it.size
                    }
                ) {
                    if (embedded) {
                        val hasWindowBlurPreview = (skin?.windowBlur ?: 0f) > 0.5f
                        val needsGlassWallpaper = !hasWindowBlurPreview &&
                            skin?.usesGlass == true &&
                            themeBgImage == null &&
                            skin.background == null &&
                            skin.orbs.isEmpty()
                        if (hasWindowBlurPreview || needsGlassWallpaper || (skin != null && skin.hasBackground)) {
                            Canvas(Modifier.matchParentSize()) {
                                if (hasWindowBlurPreview) {
                                    drawStudioAtmosphericBackdrop(dark)
                                    val tint = skin?.blurTint ?: palette.background.copy(alpha = 0.58f)
                                    drawRect(tint)
                                } else if (needsGlassWallpaper) {
                                    drawStudioAtmosphericBackdrop(dark)
                                }
                                if (skin != null && skin.hasBackground) {
                                    drawSkinBackground(skin, size, themeBgImage)
                                }
                            }
                        }
                    } else {
                        if (skin != null && skin.hasBackground && blurDp == null && bgAlpha > 0.01f) {
                            Canvas(Modifier.matchParentSize().graphicsLayer { alpha = bgAlpha }) { drawSkinBackground(skin, size, themeBgImage) }
                        }
                        if (hasMedia && bgAlpha > 0.01f) {
                            if (video) KeyboardVideo(settings, Modifier.matchParentSize(), bgAlpha)
                            else if (image != null) KeyboardPhoto(image, settings, Modifier.matchParentSize(), bgAlpha)
                            if (settings.bgDim > 0f) Box(Modifier.matchParentSize().background(palette.background.copy(alpha = settings.bgDim * bgAlpha)))
                        }
                    }
                    // фон — до самых краёв экрана, клавиши — в стороне от выреза камеры, боковой панели навигации
                    // и скруглённых углов экрана; отступы одинаковые с обеих сторон, иначе в альбомной одна
                    // половина упиралась в край, а у другой был пустой вырез
                    val side = if (embedded) 0.dp else with(density) {
                        val l = safeEdges.getLeft(this, LayoutDirection.Ltr)
                        val r = safeEdges.getRight(this, LayoutDirection.Ltr)
                        max(max(l, r).toDp(), if (settings.landscape) 20.dp else 0.dp)
                    }
                    Box(
                        Modifier.fillMaxWidth()
                            // плавающая не стоит у края экрана: отступы под панель навигации и вырез ей не нужны
                            .then(
                                if (floating || embedded) Modifier
                                else Modifier.padding(horizontal = side)
                            )
                            .padding(bottom = bottom)
                            .then(if (animateOnContent) openTransform else Modifier)
                    ) {
                        val screenSettings = remember(settings, keyHeight) {
                            if (settings.keyHeightDp == keyHeight) settings else settings.copy(keyHeightDp = keyHeight)
                        }
                        KeyboardScreen(
                            state = state,
                            actions = actions,
                            voice = voice,
                            settings = screenSettings,
                            palette = palette,
                            font = font,
                            bottomGap = screenBottomGap,
                            isolated = embedded || LocalKeyboardIsolated.current,
                            externalPopup = popupController,
                            externalGlide = glideController
                        )
                    }
                    // ободок стеклянного листа: светлая линия по верхнему краю, по скруглениям уходит в ничто
                    skin?.edge?.let { edge ->
                        Canvas(Modifier.matchParentSize()) { drawTopEdge(edge, corner.dp.toPx()) }
                    }
                    // улучшение текста и голосовой ввод: аура Kumo включается только в ИИ-режиме (без ИИ — без эффектов)
                    if (!embedded) {
                        val aiVoiceEnabled = settings.whisperVoice || settings.aiVoiceCleanup
                        val voiceRec = voice.listening && state.panel == ActivePanel.KEYBOARD
                        val voiceRecog = (voice.recognizing || voice.processing) && state.panel == ActivePanel.KEYBOARD
                        val voiceInline = voice.isInlineActive && state.panel == ActivePanel.KEYBOARD
                        val aiRecording = voiceRec && aiVoiceEnabled
                        val lightVoiceActive = voiceInline && !aiVoiceEnabled && !state.aiBusy && !state.voiceCleaning
                        AiGlowOverlay(
                            recording = aiRecording,
                            lightVoiceActive = lightVoiceActive,
                            lightVoiceRecording = voiceRec && !aiVoiceEnabled,
                            lightVoiceRecognizing = voiceRecog && !aiVoiceEnabled,
                            partialText = if (voiceRec && !voice.whisperMode) voice.partial else "",
                            permissionPrompt = voice.permissionPrompt && state.panel == ActivePanel.KEYBOARD,
                            needsFallback = voice.needsFallback && state.panel == ActivePanel.KEYBOARD,
                            rms = if (voiceRec) voice.rms else 0f,
                            busy = state.aiBusy,
                            voiceCleaning = state.voiceCleaning || (aiVoiceEnabled && voiceRecog),
                            done = state.aiDone,
                            voiceDone = state.voiceCleanDone,
                            errorMessage = voice.inlineError,
                            statusLabel = if (voiceRecog && !state.voiceCleaning && !voice.whisperMode) tr("Распознаю…") else state.aiStatusLabel,
                            kumoStyle = KumoStyle.resolve(settings.kumoStyle, ExpressiveCloud.isCachedSupporter(context)),
                            palette = palette,
                            font = font,
                            cornerDp = corner.dp,
                            headerShown = settings.showHeader,
                            onStopRecording = { actions.toggleVoice() },
                            onCancelRecording = { actions.cancelVoice() },
                            onRequestMic = { actions.requestMicPermission() },
                            onOpenFallback = { actions.openVoiceFallback() }
                        )
                    }
                    overlayContent?.invoke(this, backdrop.coords, rootSize)
                }
            }
          }
          if (embedded) {
              renderKeyboardSurface(settings.keyHeightDp)
          } else {
              ModScreenFrame(modScreen, palette, font, onModBounds, normal = {
                  FloatingFrame(floating, settings, safeEdges, palette, corner, onFloatBounds) { keyHeight ->
                      renderKeyboardSurface(keyHeight)
                  }
              }) { screen, rotated ->
                  val screenSettings = if (rotated) settings.forLandscape(configuration.screenWidthDp) else settings
                  KeyboardScreen(state, actions, voice, screenSettings, palette, font, screen)
              }
          }
        }
    }
    }
    if (embedded) {
        CompositionLocalProvider(
            LocalLayoutDirection provides LayoutDirection.Ltr,
            LocalKeyboardIsolated provides true,
            LocalStudioBounds provides studioBounds
        ) {
            rootContent()
        }
    } else {
        rootContent()
    }
}

/**
 * Плавающая клавиатура: окно клавиатуры во весь экран и прозрачное, сама клавиатура — карточка, которую
 * таскают за ручку сверху. Касания мимо карточки уходят приложению (границы сообщаются сервису).
 * Положение читается только при раскладке: перетаскивание не перекомпоновывает клавиатуру.
 */
@Composable
internal fun FloatingFrame(
    enabled: Boolean,
    settings: KeyboardSettings,
    safeEdges: WindowInsets,
    palette: KeyPalette,
    cornerDp: Float,
    onBounds: (android.graphics.Rect?) -> Unit,
    content: @Composable (Float) -> Unit
) {
    if (!enabled) {
        LaunchedEffect(Unit) { onBounds(null) }
        content(settings.keyHeightDp)
        return
    }
    val context = LocalContext.current
    val isolated = LocalKeyboardIsolated.current
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(safeEdges)) {
        val density = LocalDensity.current
        val conf = LocalConfiguration.current
        // на случай прошивки, где окно клавиатуры не ограничивает высоту: берём высоту экрана
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth.toFloat() else with(density) { conf.screenWidthDp.dp.toPx() }
        val maxH = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else with(density) { conf.screenHeightDp.dp.toPx() }
        // ширину можно тянуть за уголок на ручке: во время жеста — живая, при отпускании сохраняется
        val liveWidth = remember { mutableStateOf(settings.floatWidth) }
        val liveHeight = remember { mutableStateOf(settings.floatKeyHeightDp) }
        LaunchedEffect(settings.floatWidth, settings.floatKeyHeightDp) {
            liveWidth.value = settings.floatWidth
            liveHeight.value = settings.floatKeyHeightDp
        }
        val widthPx = maxW * liveWidth.value
        val kbH = remember { mutableIntStateOf(0) }
        val pos = remember(maxW, maxH) { mutableStateOf<Offset?>(null) }
        // пока тянут уголок: правый и нижний края карточки стоят на месте, растёт она влево-вверх, к пальцу
        val anchorRight = remember { mutableStateOf<Float?>(null) }
        val anchorBottom = remember { mutableStateOf<Float?>(null) }
        val fx = settings.floatX
        val fy = settings.floatY
        fun place(): Offset {
            val width = maxW * liveWidth.value
            val freeX = (maxW - width).coerceAtLeast(0f)
            val freeY = (maxH - kbH.intValue).coerceAtLeast(0f)
            val base = pos.value ?: Offset(freeX * fx, freeY * (1f - fy))
            val p = Offset(anchorRight.value?.let { it - width } ?: base.x, anchorBottom.value?.let { it - kbH.intValue } ?: base.y)
            return Offset(p.x.coerceIn(0f, freeX), p.y.coerceIn(0f, freeY))
        }
        fun save() {
            if (isolated) return
            val p = place()
            val freeX = (maxW * (1f - liveWidth.value)).coerceAtLeast(1f)
            val freeY = (maxH - kbH.intValue).coerceAtLeast(1f)
            KeyboardPrefs.edit(context) {
                putFloat("float_x", (p.x / freeX).coerceIn(0f, 1f))
                putFloat("float_y", (1f - p.y / freeY).coerceIn(0f, 1f))
            }
        }
        val shape = RoundedCornerShape(cornerDp.dp)
        val handleBg = palette.background.copy(alpha = max(palette.background.alpha, 0.94f))
        Column(
            Modifier
                .offset { place().let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                .width(with(density) { widthPx.toDp() })
                .onSizeChanged { kbH.intValue = it.height }
                .onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    onBounds(android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.roundToInt(), b.bottom.roundToInt()))
                }
                .shadow(10.dp, shape)
                .clip(shape)
        ) {
            Box(
                Modifier.fillMaxWidth().height(26.dp).background(handleBg)
                    .pointerInput(maxW, maxH, widthPx) {
                        detectDragGestures(onDragEnd = { save() }, onDragCancel = { save() }) { change, drag ->
                            change.consume()
                            pos.value = place() + drag
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(width = 44.dp, height = 5.dp).clip(CircleShape).background(palette.onFunc.copy(alpha = 0.45f)))
                // уголок (левый верхний угол карточки): влево — шире, вверх — выше клавиши; размер меняется сразу.
                Box(
                    Modifier.align(Alignment.CenterStart).padding(start = 2.dp).size(width = 36.dp, height = 26.dp)
                        .pointerInput(maxW) {
                            var startW = 0f
                            var startH = 0f
                            var dxSum = 0f
                            var dySum = 0f
                            fun finish() {
                                val p = place()
                                anchorRight.value = null
                                anchorBottom.value = null
                                pos.value = p
                                if (!isolated) {
                                    KeyboardPrefs.edit(context) {
                                        putFloat("float_width", liveWidth.value)
                                        putFloat("float_key_height_dp", liveHeight.value)
                                    }
                                }
                                save()
                            }
                            detectDragGestures(
                                onDragStart = {
                                    val p = place()
                                    startW = liveWidth.value
                                    startH = liveHeight.value
                                    dxSum = 0f
                                    dySum = 0f
                                    anchorRight.value = p.x + maxW * startW
                                    anchorBottom.value = p.y + kbH.intValue
                                },
                                onDragEnd = { finish() },
                                onDragCancel = { finish() }
                            ) { change, drag ->
                                change.consume()
                                dxSum += drag.x
                                dySum += drag.y
                                liveWidth.value = (startW - dxSum / maxW).coerceIn(0.5f, 1f)
                                // ~4 ряда клавиш: палец вверх на N dp — клавиатура выше примерно на столько же
                                val h = ((startH - dySum / density.density / 4f) * 2f).roundToInt() / 2f
                                liveHeight.value = h.coerceIn(28f, 88f)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(palette.func), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.OpenInFull, tr("Изменить размер"), tint = palette.onFunc, modifier = Modifier.size(14.dp))
                    }
                }
                // вернуть клавиатуру вниз, на обычное место
                Box(
                    Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).size(22.dp).clip(CircleShape).background(palette.func)
                        .clickable { if (!isolated) KeyboardPrefs.edit(context) { putBoolean("floating_keyboard", false) } },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.VerticalAlignBottom, tr("Закрепить внизу"), tint = palette.onFunc, modifier = Modifier.size(15.dp))
                }
            }
            content(liveHeight.value)
        }
    }
}

@Composable
internal fun KeyboardScreen(
    state: KeyboardState,
    actions: KeyboardActions,
    voice: VoiceInput,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    modScreen: ModScreen? = null,
    bottomGap: Dp? = null,
    isolated: Boolean = LocalKeyboardIsolated.current,
    externalPopup: PopupController? = null,
    externalGlide: GlideController? = null
) {
    val popup = externalPopup ?: remember { PopupController() }
    val glide = externalGlide ?: remember { GlideController() }
    val layer = remember { CoordsHolder() }
    val studioBounds = LocalStudioBounds.current
    val merge = if (settings.glassMerge && Build.VERSION.SDK_INT >= 33 && LocalSkin.current?.usesGlass == true) {
        remember(layer) { GlassMerge(layer) }
    } else null
    val popupBackdrop = rememberGraphicsLayer()
    val glassPopup = LocalSkin.current?.popup?.material == SkinMaterial.GLASS
    if (!isolated) {
        DisposableEffect(settings.dynamicShadows) {
            ScriptHost.setDynamicShadows(settings.dynamicShadows)
            onDispose { if (settings.dynamicShadows) ScriptHost.setDynamicShadows(false) }
        }
    }
    val spec = remember(settings.shapePreset, settings.waveCount, settings.waveAmplitudePercent, settings.shapeAmount) { settings.accentSpec().accent(settings) }
    val panel = state.panel
    val lang = remember(state.language, settings.langLayouts, Languages.extra) {
        Languages.applyUserLayouts(settings.langLayouts)
        Languages.withUser(state.language)
    }
    // The letter layout sets the height; symbol rows share that space.
    val letters = if (state.numberPad) 4 else lang.rows.size + 1
    val numbers = settings.showNumberRow && !state.numberPad
    val rowWeight = letters + if (numbers) settings.numberRowScale else 0f
    val rowGaps = letters - if (numbers) 0 else 1
    val bodyHeight = (settings.keyHeightDp * rowWeight + settings.rowSpacingDp * rowGaps).dp
    val skin = LocalSkin.current
    val trailColor = skin?.trail ?: palette.accent.copy(alpha = 0.85f)
    val trailWidth = skin?.trailWidth ?: 7f
    val trailGlow = skin?.trailGlow
    val effectiveAnimPanel = if (settings.animPress == "THEME" && settings.animPanel == "WAVE") {
        skin?.animPanel ?: settings.animPanel
    } else settings.animPanel
    val effectiveAnimPopup = if (settings.animPress == "THEME" && settings.animPopup == "POP") {
        skin?.animPopup ?: settings.animPopup
    } else settings.animPopup
    val density = LocalDensity.current
    if (!isolated) {
        SideEffect {
            KeyboardGeometry.layer = layer
            KeyboardGeometry.density = density
            KeyboardGeometry.actions = actions
            KeyboardGeometry.palette = palette
        }
        DisposableEffect(layer) {
            onDispose { if (KeyboardGeometry.layer === layer) KeyboardGeometry.layer = null }
        }
    }
    val gap = if (settings.landscape) 4.dp else 8.dp
    val effectiveBottomGap = bottomGap ?: gap
    val hasToolbarItems = rememberHasToolbarItems(settings)
    val showHeaderBar by remember(state, settings, hasToolbarItems, voice) {
        derivedStateOf { shouldShowHeaderBar(state, settings, hasToolbarItems, voice) }
    }
    val hasTopBar = showHeaderBar ||
        (settings.editBar && !settings.landscape) ||
        (settings.pinnedTools && hasToolbarItems && panel == ActivePanel.KEYBOARD && !state.toolbarOpen)
    val skinCorner = LocalSkin.current?.corner ?: 24f
    // При скруглённых верхних углах без шапки даём небольшой верхний отступ, чтобы угловые клавиши
    // (Q / P) гармонично вписывались в дугу и никогда не обрезались
    val topPad = if (!hasTopBar && !settings.floating && settings.roundTopWithoutHeader && skinCorner > 0f) {
        gap + if (settings.landscape) 2.dp else 4.dp
    } else gap
    var keyAreaHeight by remember(modScreen) { mutableIntStateOf(0) }

    Box(
        (if (modScreen == null) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).onGloballyPositioned {
            layer.coords = it
            studioBounds?.layer?.coords = it
        }
            .then(if (!isolated && ModFx.wantsPointer) Modifier.modPointerWatch() else Modifier)
    ) {
        Box(
            (if (modScreen == null) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).drawWithContent {
                if (glassPopup && popup.isExpanded) {
                    popupBackdrop.record { this@drawWithContent.drawContent() }
                    drawLayer(popupBackdrop)
                } else {
                    drawContent()
                }
            }
        ) {
        // слой мода под клавишами — первым, чтобы клавиши легли поверх
        if (!isolated) ScriptBackgroundLayer()
        modScreen?.panel?.let {
            ScriptPanelView(it, palette, font, Modifier.fillMaxSize().padding(
                top = 52.dp, bottom = with(density) { keyAreaHeight.toDp() }
            ))
        }
        if (merge != null) GlassMergeLayer(merge, palette.background)
        if (modScreen?.keys != false) Column(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                .then(if (modScreen?.panel != null) Modifier.onSizeChanged { keyAreaHeight = it.height } else Modifier)
                .then(if (!isolated && ModFx.layerActive) Modifier.modKeyboardLayer() else Modifier)
                .padding(start = settings.sidePaddingDp.dp, end = settings.sidePaddingDp.dp, top = topPad, bottom = effectiveBottomGap),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            val hideTopBar = !isolated && (state.spaceTrackpadActive || state.spaceCursorMoving)
            val topBarAlpha by animateFloatAsState(if (hideTopBar) 0f else 1f, tween(150), label = "TopBarCursorHide")
            if (hasTopBar) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { alpha = topBarAlpha }
                        .then(
                            if (!hideTopBar) Modifier else Modifier.pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                    }
                                }
                            }
                        ),
                    verticalArrangement = Arrangement.spacedBy(gap)
                ) {
                    if (settings.editBar && !settings.landscape) EditBar(state, actions, palette)
                    // закреплённая панель функций — одна: если строку инструментов открыли в заголовке или все кнопки скрыты, она не нужна
                    if (settings.pinnedTools && hasToolbarItems && panel == ActivePanel.KEYBOARD && !state.toolbarOpen) {
                        Box(Modifier.fillMaxWidth().height((if (settings.landscape) settings.headerHeightDp - 8f else settings.headerHeightDp).dp), contentAlignment = Alignment.Center) {
                            ToolbarPill(state, actions, settings, palette)
                        }
                    }
                    // верхнюю панель можно убрать совсем; если скрыты все кнопки панели инструментов и нет подсказок, строка сворачивается
                    if (showHeaderBar) {
                        HeaderBar(state, actions, settings, palette, font, spec, voice)
                    }
                }
            }
            // Вспомогательные панели (Переводчик, ИИ, поиск эмодзи/GIF) никогда не анимируют высоту окна
            // через expandVertically — иначе WRAP_CONTENT IME-окно и приложение под ним переразмечаются каждый кадр и дёргаются.
            // Вместо этого панель сразу занимает финальную высоту и плавно появляется только через GPU graphicsLayer.
            val barAnim = settings.panelAnimations && !state.instantUi
            val barSpeed = settings.panelAnimSpeed.coerceIn(0.5f, 2f)
            val activeAuxBar: ActivePanel? = when (panel) {
                ActivePanel.TRANSLATE,
                ActivePanel.EMOJI_SEARCH,
                ActivePanel.GIF_SEARCH,
                ActivePanel.AI_PROMPT,
                ActivePanel.SCRIPT_INPUT -> panel
                ActivePanel.AI_GENERATE -> if (state.aiGenerateEditing) panel else null
                else -> null
            }
            if (activeAuxBar != null) {
                val auxKey = activeAuxBar
                val auxProgress = remember(auxKey) { Animatable(if (barAnim) 0f else 1f) }
                LaunchedEffect(auxKey, barAnim, barSpeed) {
                    if (!barAnim) {
                        auxProgress.snapTo(1f)
                    } else {
                        auxProgress.snapTo(0f)
                        auxProgress.animateTo(
                            1f,
                            spring(dampingRatio = 0.72f, stiffness = 460f * barSpeed * barSpeed)
                        )
                    }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = auxProgress.value.coerceIn(0f, 1.08f)
                            alpha = p.coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(0.5f, 1f)
                            translationY = (1f - p) * 14.dp.toPx()
                            scaleX = 0.94f + 0.06f * p
                            scaleY = 0.88f + 0.12f * p
                        }
                ) {
                    when (activeAuxBar) {
                        ActivePanel.TRANSLATE -> TranslatorBar(state, actions, settings, palette, font)
                        ActivePanel.EMOJI_SEARCH -> EmojiSearchBar(state, actions, settings, palette, font)
                        ActivePanel.GIF_SEARCH -> GifSearchBar(state, actions, palette, font)
                        ActivePanel.AI_PROMPT -> AiWriteBar(state, actions, palette, font)
                        ActivePanel.AI_GENERATE -> AiGenerateBar(state, actions, palette, font)
                        ActivePanel.SCRIPT_INPUT -> ScriptInputBar(actions, palette, font)
                        else -> Unit
                    }
                }
            }
            CompositionLocalProvider(LocalGlassMerge provides merge) {
                val fullBodyPanel = panel == ActivePanel.AI_WRITE || (panel == ActivePanel.AI_GENERATE && !state.aiGenerateEditing)
                val panelBodyHeight = if (fullBodyPanel && !showHeaderBar) {
                    val headerH = if (settings.landscape) (settings.headerHeightDp - 8f).coerceAtLeast(32f) else settings.headerHeightDp
                    val base = bodyHeight + headerH.dp + gap
                    if (!isolated && !settings.floating && !settings.landscape) max(base.value, 336f).dp else base
                } else bodyHeight
                Box(Modifier.fillMaxWidth().height(panelBodyHeight)) {
                    val bodyPanel = when {
                        panel == ActivePanel.AI_GENERATE && !state.aiGenerateEditing -> ActivePanel.AI_GENERATE
                        panel == ActivePanel.EMOJI || panel == ActivePanel.GIF || panel == ActivePanel.CLIPBOARD ||
                            panel == ActivePanel.VOICE || panel == ActivePanel.PLUGINS || panel == ActivePanel.SNIPPETS || panel == ActivePanel.AI_WRITE -> panel
                        else -> ActivePanel.KEYBOARD
                    }
                    val targetBody = if (bodyPanel == ActivePanel.KEYBOARD) {
                        KeyboardBody(bodyPanel, state.symbolsPage, lang)
                    } else {
                        KeyboardBody(bodyPanel)
                    }
                    if (settings.panelAnimations && effectiveAnimPanel != "NONE") {
                        val motion = remember(effectiveAnimPanel, settings.panelAnimSpeed) {
                            KeyboardBodyMotion(effectiveAnimPanel, settings.panelAnimSpeed)
                        }
                        AnimatedContent(
                            targetState = targetBody,
                            transitionSpec = {
                                val instant = state.instantUi
                                val enter = if (instant || (motion.staggersKeys && targetState.language != null)) {
                                    EnterTransition.None
                                } else motion.enter()
                                val exit = if (instant || (motion.staggersKeys && initialState.language != null)) {
                                    ExitTransition.None
                                } else motion.exit()
                                (enter togetherWith exit).using(null)
                            },
                            modifier = Modifier.fillMaxSize(),
                            label = "Keyboard body"
                        ) { target ->
                            val active = target == targetBody
                            val keyMotion = motion.takeIf { it.staggersKeys && !state.instantUi }
                            Box(Modifier.fillMaxSize().then(if (active) Modifier else Modifier.inactiveBody())) {
                                PanelBody(target, state, actions, voice, settings, palette, font, spec, popup, layer, glide,
                                    active = active, keyMotion = keyMotion, animationScope = this@AnimatedContent)
                            }
                        }
                    } else {
                        PanelBody(targetBody, state, actions, voice, settings, palette, font, spec, popup, layer, glide)
                    }
                }
            }
        }
        }
        GlideTrailLayer(glide, trailColor, settings.glideTrail, widthDp = trailWidth, glowColor = trailGlow)
        if (!isolated) ScriptOverlayLayer()
        PopupLayer(popup, palette, font, spec.decor(settings), effectiveAnimPopup, settings.pressAnimSpeed, settings.popupStyle, popupBackdrop)
        if (!isolated) {
            ScriptFrameTicker()
            ModFxTicker()
        }
    }
}

private data class KeyboardBody(val panel: ActivePanel, val page: Int = 0, val language: KeyboardLanguage? = null)

private class KeyboardBodyMotion(private val style: String, private val speed: Float) {
    val byRow = style == "CASCADE" || style == "SWEEP"
    val byKey = when (style) {
        "WAVE", "WAVE_SCALE", "CENTER", "SPLIT", "FOLD" -> true
        else -> false
    }
    val staggersKeys = byRow || byKey

    private fun ms(value: Int) = (value / speed).roundToInt()

    fun enter(delay: Int = 0): EnterTransition {
        val fade = fadeIn(tween(ms(145), ms(delay)))
        val sp = spring<Float>(dampingRatio = 0.82f, stiffness = 520f * speed * speed)
        return when (style) {
            "FADE" -> fade
            "WAVE", "WAVE_SCALE", "CENTER" -> fade + scaleIn(sp, initialScale = 0.94f) + slideInVertically(
                spring(dampingRatio = 0.82f, stiffness = 520f * speed * speed)
            ) { it / 14 }
            "SPLIT" -> fade + slideInHorizontally(tween(ms(215), ms(delay))) { it / 8 }
            "FOLD" -> fade + slideInVertically(tween(ms(215), ms(delay))) { it / 10 }
            "SWEEP" -> fade + slideInHorizontally(tween(ms(195), ms(delay), easing = LinearOutSlowInEasing)) { it / 15 }
            "CASCADE" -> fade + slideInVertically(tween(ms(195), ms(delay), easing = LinearOutSlowInEasing)) { it / 7 }
            "SLIDE" -> fade + slideInVertically(tween(ms(175), ms(delay), easing = FastOutSlowInEasing)) { it / 5 }
            else -> fade + scaleIn(sp, initialScale = 0.94f)
        }
    }

    fun exit(delay: Int = 0): ExitTransition {
        val fade = fadeOut(tween(ms(95), ms(delay), easing = FastOutLinearInEasing))
        return when (style) {
            "SWEEP" -> fade + slideOutHorizontally(tween(ms(85), ms(delay))) { -it / 20 }
            "CASCADE", "SLIDE" -> fade + slideOutVertically(tween(ms(85), ms(delay))) { -it / 10 }
            "FADE" -> fade
            else -> fade + scaleOut(tween(ms(105), ms(delay)), targetScale = 0.96f)
        }
    }

    fun AnimatedVisibilityScope.row(modifier: Modifier, index: Int): Modifier =
        modifier.animateEnterExit(enter(45 + index * 14), exit(index * 7))

    @Composable
    fun progress(scope: AnimatedVisibilityScope): KeyWaveProgress {
        val reveal = scope.transition.animateFloat(
            transitionSpec = { tween(ms(340), easing = LinearEasing) }, label = "Reveal keys"
        ) { if (it == EnterExitState.PreEnter) 0f else 1f }
        val conceal = scope.transition.animateFloat(
            transitionSpec = { tween(ms(150), easing = LinearEasing) }, label = "Conceal keys"
        ) { if (it == EnterExitState.PostExit) 1f else 0f }
        return remember(reveal, conceal, style) { KeyWaveProgress(reveal, conceal, style) }
    }
}

private class KeyWaveProgress(
    private val reveal: State<Float>,
    private val conceal: State<Float>,
    private val style: String
) {
    fun modifier(row: Float, column: Float): Modifier {
        val x = column * 2f - 1f
        val y = row * 2f - 1f
        val distance = max(abs(x), abs(y))
        val start = when (style) {
            "CENTER" -> 0.03f + 0.32f * distance
            "SPLIT" -> 0.03f + 0.24f * (1f - abs(x)) + 0.07f * row
            "FOLD" -> 0.03f + 0.30f * (1f - row)
            else -> 0.02f + 0.22f * row + 0.14f * column
        }
        val leaveStart = if (style == "CENTER") (1f - distance) * 0.39f else
            0.24f * (1f - row) + 0.16f * (1f - column)
        return Modifier.graphicsLayer {
            val progress = FastOutSlowInEasing.transform(((reveal.value - start) / 0.34f).coerceIn(0f, 1f))
            val leaving = FastOutLinearInEasing.transform(((conceal.value - leaveStart) / 0.60f).coerceIn(0f, 1f))
            alpha = progress * (1f - leaving)
            compositingStrategy = CompositingStrategy.ModulateAlpha
            val remaining = 1f - progress
            when (style) {
                "CENTER" -> {
                    translationX = -x * 24.dp.toPx() * (remaining + leaving)
                    translationY = -y * 16.dp.toPx() * (remaining + leaving)
                    scaleX = 1f - 0.36f * remaining - 0.20f * leaving
                    scaleY = scaleX
                }
                "SPLIT" -> {
                    val side = if (column < 0.5f) -1f else 1f
                    translationX = side * (36.dp.toPx() * remaining + 22.dp.toPx() * leaving)
                    rotationZ = side * (9f * remaining + 5f * leaving)
                }
                "FOLD" -> {
                    transformOrigin = TransformOrigin(0.5f, 0.85f)
                    cameraDistance = 80.dp.toPx()
                    rotationX = 76f * remaining - 48f * leaving
                    translationY = 10.dp.toPx() * remaining
                }
                else -> {
                    translationY = 14.dp.toPx() * remaining - 7.dp.toPx() * leaving
                    if (style == "WAVE_SCALE") {
                        scaleX = 1f - 0.30f * remaining - 0.12f * leaving
                        scaleY = scaleX
                    }
                }
            }
        }
    }
}

private fun Modifier.inactiveBody(): Modifier =
    semantics { hideFromAccessibility() }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }

@Composable
private fun PanelBody(
    target: KeyboardBody,
    state: KeyboardState,
    actions: KeyboardActions,
    voice: VoiceInput,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    spec: WavySpec,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController,
    active: Boolean = true,
    keyMotion: KeyboardBodyMotion? = null,
    animationScope: AnimatedVisibilityScope? = null
) {
    val studioBounds = LocalStudioBounds.current
    val isPanel = target.panel == ActivePanel.EMOJI ||
        target.panel == ActivePanel.GIF ||
        target.panel == ActivePanel.CLIPBOARD ||
        target.panel == ActivePanel.VOICE ||
        target.panel == ActivePanel.PLUGINS ||
        target.panel == ActivePanel.SNIPPETS ||
        target.panel == ActivePanel.AI_WRITE ||
        target.panel == ActivePanel.AI_GENERATE
    if (isPanel) {
        if (studioBounds != null && active) {
            DisposableEffect(studioBounds, target.panel) {
                onDispose { studioBounds.panel.coords = null }
            }
        }
        Box(
            Modifier.fillMaxSize().then(
                if (studioBounds != null && active) Modifier.onGloballyPositioned { studioBounds.panel.coords = it }
                else Modifier
            )
        ) {
            when (target.panel) {
                ActivePanel.EMOJI -> EmojiPanel(state.emojiRecents, actions, settings, palette, font)
                ActivePanel.GIF -> GifPanel(state, actions, settings, palette, font)
                ActivePanel.CLIPBOARD -> ClipboardPanel(state, actions, settings, palette, font)
                ActivePanel.VOICE -> VoicePanel(state, actions, voice, palette, font, spec)
                ActivePanel.PLUGINS -> PluginsPanel(state, actions, palette, font)
                ActivePanel.SNIPPETS -> SnippetsPanel(actions, settings, palette, font)
                ActivePanel.AI_WRITE -> AiWritingPanel(state, actions, palette, font)
                ActivePanel.AI_GENERATE -> AiGeneratePanel(state, actions, palette, font)
                else -> Unit
            }
        }
    } else {
        target.language?.let { lang ->
            KeyArea(target.page, state, lang, actions, settings, palette, font, popup, layer, glide,
                active, keyMotion, animationScope)
        } ?: Unit
    }
}

/** Режим одной руки: клавиатура сжимается к краю, на свободном месте — кнопки «перенести» и «развернуть». */
@Composable
private fun KeyArea(
    page: Int,
    state: KeyboardState,
    lang: KeyboardLanguage,
    actions: KeyboardActions,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController,
    active: Boolean,
    keyMotion: KeyboardBodyMotion?,
    animationScope: AnimatedVisibilityScope?
) {
    val mode = settings.oneHanded
    if (mode != "LEFT" && mode != "RIGHT") {
        // своя ширина (на планшете клавиши во всю ширину слишком длинные) — клавиши по центру
        if (settings.keyboardWidth < 0.99f) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth(settings.keyboardWidth)) {
                    KeyGrid(page, state, lang, actions, settings, palette, font, popup, layer, glide, active, keyMotion, animationScope)
                }
            }
        } else KeyGrid(page, state, lang, actions, settings, palette, font, popup, layer, glide, active, keyMotion, animationScope)
        return
    }
    val context = LocalContext.current
    val w = settings.oneHandedWidth
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (mode == "RIGHT") OneHandRail(Modifier.weight(1f - w), palette, mode, context)
        Box(Modifier.weight(w).fillMaxHeight()) {
            KeyGrid(page, state, lang, actions, settings, palette, font, popup, layer, glide, active, keyMotion, animationScope)
        }
        if (mode == "LEFT") OneHandRail(Modifier.weight(1f - w), palette, mode, context)
    }
}

@Composable
internal fun OneHandRail(modifier: Modifier, palette: KeyPalette, mode: String, context: Context) {
    val isolated = LocalKeyboardIsolated.current
    Column(
        modifier.fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(16.dp)).background(palette.func)
                .clickable { if (!isolated) KeyboardPrefs.edit(context) { putString("one_handed", if (mode == "LEFT") "RIGHT" else "LEFT") } },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.SwapHoriz, "Перенести", tint = palette.onFunc) }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(palette.accentSoft)
                .clickable { if (!isolated) KeyboardPrefs.edit(context) { putString("one_handed", "OFF") } },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.OpenInFull, "Развернуть", tint = palette.onAccentSoft) }
    }
}

@Composable
private fun KeyGrid(
    page: Int,
    state: KeyboardState,
    lang: KeyboardLanguage,
    actions: KeyboardActions,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController,
    active: Boolean,
    keyMotion: KeyboardBodyMotion?,
    animationScope: AnimatedVisibilityScope?
) {
    val enter = state.enterAction
    val pluginLayouts = PluginRepository.layouts
    val scriptLayouts = ScriptHost.layoutOverrides
    val langLabels = remember(settings.languages, Languages.extra) { Languages.enabled(settings).map { it.label } }
    val split = settings.isSplitActive(LocalConfiguration.current, state.numberPad)
    val letterRows = remember(
        lang, lang.rows, page, settings.showNumberRow, settings.showGlobeKey, settings.showEmojiKey, settings.punctuationKeys,
        settings.spaceLeftKey, settings.spaceRightKey, langLabels, pluginLayouts, scriptLayouts, settings.userLayouts
    ) {
        KeyboardLayouts.rows(
            lang, page, settings.showNumberRow, settings.showGlobeKey, settings.showEmojiKey, settings.punctuationKeys,
            langLabels, settings.spaceLeftKey, settings.spaceRightKey, settings.userLayoutMap
        )
    }
    val padRows = remember(state.phoneField) { KeyboardLayouts.numberPad(state.phoneField) }
    val baseRows = if (state.numberPad) padRows else letterRows
    val rows = remember(baseRows, split) { if (split) KeyboardLayouts.split(baseRows) else baseRows }
    // удержание как в Gboard: символ с того же места на странице «?123»
    val holdSymbols = remember(lang, page, settings.holdMode, baseRows, pluginLayouts, scriptLayouts, settings.userLayouts, state.numberPad) {
        if (state.numberPad || settings.holdMode != "SYMBOLS" || page != 0) emptyMap()
        else KeyboardLayouts.holdSymbols(baseRows, KeyboardLayouts.rows(lang, 1, false, user = settings.userLayoutMap))
    }
    // Переключение Shift не должно перекомпоновывать KeyGrid и все 33 KeyView — читается только внутри KeyFace и клавиши Shift.
    val upperState = remember(state, page) { derivedStateOf { state.shift != ShiftState.OFF && page == 0 } }
    val liveUpperLambda = remember(state) { { state.shift != ShiftState.OFF && state.symbolsPage == 0 } }
    val glideEnabled = settings.glideTyping && state.glideAllowed && page == 0 && lang.composer == Composer.NONE
    val dense = remember(page, rows) { page == 0 && rows.any { r -> r.keys.count { it.type == KeyType.CHARACTER } >= 11 } }
    val hSpace = (if (dense) min(settings.keySpacingDp, 4f) else settings.keySpacingDp).dp
    val wave = if (keyMotion?.byKey == true && animationScope != null) keyMotion.progress(animationScope) else null
    val openReveal = LocalOpenReveal.current
    val isolated = LocalKeyboardIsolated.current
    val trackpad = if (isolated) null else remember(state) { SpaceTrackpadController(state) }
    if (trackpad != null) {
        DisposableEffect(trackpad) {
            onDispose { trackpad.set(false, false) }
        }
    }
    val trackpadActive = !isolated && state.spaceTrackpadActive
    val keyBlur by animateDpAsState(if (trackpadActive) 12.dp else 0.dp, tween(120), label = "TrackpadBlur")
    val keyDim by animateFloatAsState(if (trackpadActive) 0.26f else 1f, tween(120), label = "TrackpadDim")
    val keyScale by animateFloatAsState(if (trackpadActive) 0.96f else 1f, tween(120), label = "TrackpadScale")
    val cSettings by rememberUpdatedState(settings)
    val cActions by rememberUpdatedState(actions)
    val trackpadMod = if (trackpad == null) Modifier else Modifier.pointerInput(trackpad) {
        val slop = 12.dp.toPx()
        awaitPointerEventScope {
            var secondId: PointerId? = null
            var secondDownAt = 0L
            var secondDownPos = Offset.Zero
            var secondLastPos = Offset.Zero
            var secondMoved = false
            while (true) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                if (!trackpad.state.spaceTrackpadActive) {
                    secondId = null
                    secondMoved = false
                    trackpad.secondPointerDown = false
                    continue
                }
                val primary = trackpad.primaryPointerId
                var anyPressed = false
                for (ch in ev.changes) {
                    if (ch.pressed) anyPressed = true
                    if (ch.id == primary) continue
                    ch.consume()
                    if (ch.changedToDownIgnoreConsumed()) {
                        if (secondId == null) {
                            secondId = ch.id
                            secondDownAt = ch.uptimeMillis
                            secondDownPos = ch.position
                            secondLastPos = ch.position
                            secondMoved = false
                            trackpad.secondPointerDown = true
                            trackpad.hadSelectionBeforeSecond = trackpad.state.spaceTrackpadSelecting
                            if (!trackpad.state.spaceTrackpadSelecting) {
                                trackpad.set(true, true)
                                cActions.keyTick()
                            }
                        }
                    } else if (ch.id == secondId) {
                        if (!ch.pressed) {
                            val dt = ch.uptimeMillis - secondDownAt
                            if (!secondMoved && dt < 300L && trackpad.hadSelectionBeforeSecond) {
                                trackpad.set(true, false)
                                cActions.keyTick()
                            }
                            secondId = null
                            secondMoved = false
                            trackpad.secondPointerDown = false
                        } else {
                            if (!secondMoved && (ch.position - secondDownPos).getDistance() > slop) {
                                secondMoved = true
                                secondLastPos = ch.position
                            }
                            if (secondMoved) {
                                val s = cSettings
                                val cursorStep = 18.dp.toPx() / s.spaceCursorSpeed.coerceIn(0.25f, 4f)
                                val stepsX = ((ch.position.x - secondLastPos.x) / cursorStep).toInt()
                                if (stepsX != 0) {
                                    secondLastPos = Offset(secondLastPos.x + stepsX * cursorStep, secondLastPos.y)
                                    cActions.spaceCursor(stepsX, select = true)
                                }
                                if (s.spaceCursorAllDirections || s.spaceSwipeVertical == "CURSOR") {
                                    val verticalStep = 32.dp.toPx() / s.spaceVerticalSpeed.coerceIn(0.25f, 4f)
                                    val stepsY = ((ch.position.y - secondLastPos.y) / verticalStep).toInt()
                                    if (stepsY != 0) {
                                        secondLastPos = Offset(secondLastPos.x, secondLastPos.y + stepsY * verticalStep)
                                        cActions.spaceCursorVertical(stepsY, select = true)
                                    }
                                }
                            }
                        }
                    }
                }
                if (!anyPressed && trackpad.primaryPointerId == null) {
                    val wasActive = trackpad.state.spaceTrackpadActive
                    trackpad.set(false, false)
                    secondId = null
                    secondMoved = false
                    if (wasActive) cActions.spaceCursorEnd()
                }
            }
        }
    }

    CompositionLocalProvider(LocalSpaceTrackpad provides trackpad) {
    Column(Modifier.fillMaxSize().then(trackpadMod), verticalArrangement = Arrangement.spacedBy(settings.rowSpacingDp.dp)) {
        rows.forEachIndexed { index, row ->
            val isNumberRow = row.heightWeight == KeyboardLayouts.NUMBER_ROW_WEIGHT
            val hasSpaceKey = row.keys.any { it.type == KeyType.SPACE }
            val rowBlurMod = if (!hasSpaceKey && (keyBlur > 0.1.dp || keyDim < 0.99f)) {
                Modifier
                    .blur(keyBlur, BlurredEdgeTreatment.Unbounded)
                    .graphicsLayer {
                        alpha = keyDim
                        scaleX = keyScale
                        scaleY = keyScale
                    }
            } else Modifier
            val rowModifier = Modifier.fillMaxWidth().weight(if (isNumberRow) settings.numberRowScale else row.heightWeight).then(rowBlurMod)
            val animatedRow = if (keyMotion?.byRow == true && animationScope != null) with(keyMotion) {
                animationScope.row(rowModifier, index)
            } else rowModifier
            // Layout definitions list keys in physical left-to-right order, including Arabic.
            Row(animatedRow, horizontalArrangement = Arrangement.Absolute.spacedBy(hSpace)) {
                val rowNorm = index.toFloat() / rows.lastIndex.coerceAtLeast(1)
                for ((column, key) in row.keys.withIndex()) {
                    if (key.type == KeyType.SPACER) {
                        Spacer(Modifier.weight(key.weight))
                        continue
                    }
                    val colNorm = column.toFloat() / row.keys.lastIndex.coerceAtLeast(1)
                    val openKeyMod = if (openReveal == null) Modifier else Modifier.graphicsLayer {
                        val (mode, stateVal) = openReveal
                        applyOpenKeyLayer(
                            mode = mode,
                            t = stateVal.value,
                            rowNorm = rowNorm,
                            colNorm = colNorm,
                            colIndex = column,
                            densityScale = density
                        )
                    }
                    val isChar = key.type == KeyType.CHARACTER
                    val trackpadKeyMod = when {
                        key.type == KeyType.SPACE -> Modifier.zIndex(2f)
                        hasSpaceKey && (keyBlur > 0.1.dp || keyDim < 0.99f) -> Modifier
                            .blur(keyBlur, BlurredEdgeTreatment.Unbounded)
                            .graphicsLayer {
                                alpha = keyDim
                                scaleX = keyScale
                                scaleY = keyScale
                            }
                        else -> Modifier
                    }
                    val keyMod = Modifier.weight(if (key.type == KeyType.ENTER && !state.numberPad) key.weight * settings.enterWidth else key.weight)
                        .fillMaxHeight()
                        .then(openKeyMod)
                        .then(wave?.modifier(rowNorm, colNorm) ?: Modifier)
                        .then(trackpadKeyMod)
                    val baseLabel = when {
                        key.type == KeyType.SPACE && (trackpadActive || state.spaceCursorMoving) ->
                            if (state.spaceTrackpadSelecting) tr("Выделение") else tr("Курсор")
                        key.type == KeyType.SPACE && (settings.incognito || state.autoIncognito) -> "🕶 ${key.label}"
                        key.type == KeyType.GLOBE -> lang.label
                        else -> key.label
                    }
                    if (key.type == KeyType.SHIFT) {
                        ShiftKeySlot(
                            state = state,
                            key = key,
                            label = baseLabel,
                            settings = settings,
                            palette = palette,
                            font = font,
                            popup = popup,
                            layer = layer,
                            glide = glide,
                            actions = actions,
                            glideEnabled = glideEnabled,
                            interactive = active,
                            numberRow = isNumberRow,
                            modifier = keyMod,
                            translatorSpace = state.panel == ActivePanel.TRANSLATE,
                            editorEnter = state.panel == ActivePanel.KEYBOARD,
                            liveUpper = liveUpperLambda,
                            gapX = hSpace,
                            gapY = settings.rowSpacingDp.dp,
                            rowIndex = index
                        )
                    } else {
                        KeyView(
                            key = key,
                            label = baseLabel,
                            upperState = if (isChar) upperState else null,
                            shift = ShiftState.OFF,
                            enterAction = if (key.type == KeyType.ENTER) enter else 0,
                            settings = settings,
                            palette = palette,
                            font = font,
                            popup = popup,
                            layer = layer,
                            glide = glide,
                            actions = actions,
                            glideEnabled = glideEnabled,
                            interactive = active,
                            numberRow = isNumberRow,
                            modifier = keyMod,
                            holdSymbol = if (isChar) holdSymbols[key] else null,
                            translatorSpace = state.panel == ActivePanel.TRANSLATE,
                            editorEnter = state.panel == ActivePanel.KEYBOARD,
                            liveUpper = liveUpperLambda,
                            gapX = hSpace,
                            gapY = settings.rowSpacingDp.dp,
                            rowIndex = index,
                            enterActionName = if (key.type == KeyType.ENTER) enterActionSelector(enter) else null
                        )
                    }
                }
            }
        }
    }
    }
}

/** Читает state.shift изолированно только для клавиши Shift, чтобы авто-капитализация не перекомпоновывала всю сетку. */
@Composable
private fun ShiftKeySlot(
    state: KeyboardState,
    key: KeyModel,
    label: String,
    settings: KeyboardSettings,
    palette: KeyPalette,
    font: FontFamily,
    popup: PopupController,
    layer: CoordsHolder,
    glide: GlideController,
    actions: KeyboardActions,
    glideEnabled: Boolean,
    interactive: Boolean,
    numberRow: Boolean,
    modifier: Modifier,
    translatorSpace: Boolean,
    editorEnter: Boolean,
    liveUpper: () -> Boolean,
    gapX: Dp,
    gapY: Dp,
    rowIndex: Int
) {
    KeyView(
        key = key,
        label = label,
        upperState = null,
        shift = state.shift,
        enterAction = 0,
        settings = settings,
        palette = palette,
        font = font,
        popup = popup,
        layer = layer,
        glide = glide,
        actions = actions,
        glideEnabled = glideEnabled,
        interactive = interactive,
        numberRow = numberRow,
        modifier = modifier,
        holdSymbol = null,
        translatorSpace = translatorSpace,
        editorEnter = editorEnter,
        liveUpper = liveUpper,
        gapX = gapX,
        gapY = gapY,
        rowIndex = rowIndex,
        enterActionName = null
    )
}

internal fun blurThemeImage(image: ImageBitmap, strength: Float): ImageBitmap {
    val bitmap = image.asAndroidBitmap()
    val scale = (144f / max(bitmap.width, bitmap.height)).coerceAtMost(1f)
    val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    val sampled = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
    val copied = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == android.graphics.Bitmap.Config.HARDWARE) {
        bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return image
    } else null
    val readable = copied ?: bitmap
    try {
        android.graphics.Canvas(sampled).drawBitmap(
            readable, null, android.graphics.Rect(0, 0, width, height),
            android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        )
    } finally {
        copied?.recycle()
    }
    val pixels = IntArray(width * height)
    val scratch = IntArray(pixels.size)
    sampled.getPixels(pixels, 0, width, 0, 0, width, height)
    val radius = (strength / 24f * 9f).roundToInt().coerceIn(1, 18)
    val count = 2 * radius + 1
    fun pass(source: IntArray, target: IntArray, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val len = if (horizontal) width else height
        for (line in 0 until lines) {
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * width + c else c * width + line
            }
            var sa = 0
            var sr = 0
            var sg = 0
            var sb = 0
            for (i in -radius..radius) {
                val p = source[idx(i)]
                sa += p ushr 24
                sr += (p ushr 16) and 255
                sg += (p ushr 8) and 255
                sb += p and 255
            }
            for (i in 0 until len) {
                target[idx(i)] = ((sa / count) shl 24) or ((sr / count) shl 16) or ((sg / count) shl 8) or (sb / count)
                val out = source[idx(i - radius)]
                val inp = source[idx(i + radius + 1)]
                sa += (inp ushr 24) - (out ushr 24)
                sr += ((inp ushr 16) and 255) - ((out ushr 16) and 255)
                sg += ((inp ushr 8) and 255) - ((out ushr 8) and 255)
                sb += (inp and 255) - (out and 255)
            }
        }
    }
    repeat(2) {
        pass(pixels, scratch, horizontal = true)
        pass(scratch, pixels, horizontal = false)
    }
    sampled.setPixels(pixels, 0, width, 0, 0, width, height)
    return sampled.asImageBitmap()
}
