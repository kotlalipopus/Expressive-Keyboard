package com.expressive.keyboard

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/** Варианты иконки приложения на рабочем столе (переключаются через activity-alias). */
internal enum class AppIconOption(
    val id: String,
    val title: String,
    val aliasClass: String,
    @DrawableRes val mipmapRes: Int
) {
    DEFAULT("default", "Новая", "com.expressive.keyboard.LauncherDefault", R.mipmap.ic_launcher),
    CLASSIC("classic", "Старая", "com.expressive.keyboard.LauncherClassic", R.mipmap.ic_launcher_classic);

    companion object {
        fun fromId(id: String): AppIconOption = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

internal object AppIcons {
    private fun stateOf(pm: PackageManager, pkg: String, option: AppIconOption): Int = runCatching {
        pm.getComponentEnabledSetting(ComponentName(pkg, option.aliasClass))
    }.getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

    private const val PREFS = "app_icon"
    private const val KEY_CHOSEN = "chosen"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Включён ли alias с учётом значения из манифеста (DEFAULT включён, CLASSIC — нет). */
    private fun isOn(pm: PackageManager, pkg: String, option: AppIconOption): Boolean =
        when (stateOf(pm, pkg, option)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> option == AppIconOption.DEFAULT
            else -> false
        }

    /** Значок скрыт: ни один launcher-alias не включён. */
    fun isHidden(context: Context): Boolean {
        val pm = context.packageManager
        val pkg = context.packageName
        return AppIconOption.entries.none { isOn(pm, pkg, it) }
    }

    /** Текущая иконка; если значок скрыт — та, что была выбрана перед скрытием. */
    fun current(context: Context): AppIconOption {
        val pm = context.packageManager
        val pkg = context.packageName
        for (option in AppIconOption.entries) {
            if (stateOf(pm, pkg, option) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return option
        }
        if (isHidden(context)) return AppIconOption.fromId(prefs(context).getString(KEY_CHOSEN, null).orEmpty())
        return AppIconOption.DEFAULT
    }

    /** Запоминает выбранную иконку, пока значок скрыт: она вернётся при показе. */
    fun rememberChoice(context: Context, option: AppIconOption) {
        prefs(context).edit().putString(KEY_CHOSEN, option.id).apply()
    }

    /**
     * Скрывает или возвращает значок на рабочем столе. MainActivity остаётся доступной
     * как settingsActivity клавиатуры (Android → Экранная клавиатура → Expressive Keyboard).
     */
    fun setHidden(context: Context, hidden: Boolean): Result<Unit> = runCatching {
        val pm = context.packageManager
        val pkg = context.packageName
        if (hidden) {
            rememberChoice(context, current(context))
            AppIconOption.entries.forEach { opt ->
                pm.setComponentEnabledSetting(
                    ComponentName(pkg, opt.aliasClass),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
        } else {
            val target = AppIconOption.fromId(prefs(context).getString(KEY_CHOSEN, null).orEmpty())
            pm.setComponentEnabledSetting(
                ComponentName(pkg, target.aliasClass),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }.onFailure { e ->
        Log.e("AppIcons", "Failed to change app icon visibility", e)
    }

    /**
     * Переключает launcher activity-alias: сначала включает новый с DONT_KILL_APP,
     * затем отключает старый с флагом 0, чтобы Android немедленно разослал ACTION_PACKAGE_CHANGED
     * и лаунчер (Pixel, One UI, HyperOS) сразу обновил значок на рабочем столе.
     */
    fun apply(context: Context, target: AppIconOption): Result<Unit> = runCatching {
        val pm = context.packageManager
        val pkg = context.packageName
        pm.setComponentEnabledSetting(
            ComponentName(pkg, target.aliasClass),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        val others = AppIconOption.entries.filter { it != target }
        others.forEachIndexed { idx, opt ->
            val flags = if (idx == others.lastIndex) 0 else PackageManager.DONT_KILL_APP
            pm.setComponentEnabledSetting(
                ComponentName(pkg, opt.aliasClass),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                flags
            )
        }
    }.onFailure { e ->
        Log.e("AppIcons", "Failed to switch app icon to ${target.aliasClass}", e)
    }
}

/** Рисует адаптивную иконку в точном видимом круге 72/108 — превью 1 в 1 совпадает с лаунчером. */
@Composable
private fun rememberAdaptiveIconPreview(mipmapRes: Int, sizePx: Int): ImageBitmap? {
    val context = LocalContext.current
    return remember(mipmapRes, sizePx) {
        runCatching {
            val drawable = ContextCompat.getDrawable(context, mipmapRes) ?: return@runCatching null
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            if (drawable is AdaptiveIconDrawable) {
                val inset = (sizePx * 0.25f).toInt()
                drawable.background?.let { bg ->
                    bg.setBounds(-inset, -inset, sizePx + inset, sizePx + inset)
                    bg.draw(canvas)
                }
                drawable.foreground?.let { fg ->
                    fg.setBounds(-inset, -inset, sizePx + inset, sizePx + inset)
                    fg.draw(canvas)
                }
            } else {
                drawable.setBounds(0, 0, sizePx, sizePx)
                drawable.draw(canvas)
            }
            bmp.asImageBitmap()
        }.getOrNull()
    }
}

@Composable
internal fun AppIconPickerCard(settings: KeyboardSettings) {
    val context = LocalContext.current
    val view = LocalView.current
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    var active by remember { mutableStateOf(AppIcons.current(context)) }
    var hidden by remember { mutableStateOf(AppIcons.isHidden(context)) }
    val previewPx = with(density) { 64.dp.roundToPx() }.coerceAtLeast(128)

    GroupItem(searchKey = "Иконка приложения") {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ItemTitle(
                Icons.Rounded.Apps,
                "Иконка приложения",
                "При смене иконки настройки закроются, чтобы рабочий стол сразу обновил значок"
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AppIconOption.entries.forEach { option ->
                    val selected = active == option
                    val tileCorner by animateDpAsState(
                        if (selected) 22.dp else 16.dp,
                        spring(dampingRatio = 0.65f, stiffness = 520f),
                        label = "iconTileCorner"
                    )
                    val iconScale by animateFloatAsState(
                        if (selected) 1.0f else 0.92f,
                        spring(dampingRatio = 0.55f, stiffness = 460f),
                        label = "iconTileScale"
                    )
                    val tileBg by animateColorAsState(
                        if (selected) cs.primaryContainer else cs.surfaceContainerLow,
                        label = "iconTileBg"
                    )
                    val borderColor by animateColorAsState(
                        if (selected) cs.primary else cs.outlineVariant.copy(alpha = 0.28f),
                        label = "iconTileBorder"
                    )
                    val preview = rememberAdaptiveIconPreview(option.mipmapRes, previewPx)

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(tileCorner))
                            .background(tileBg)
                            .border(if (selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(tileCorner))
                            .clickable {
                                if (active != option && hidden) {
                                    // Значок скрыт: только запоминаем выбор, он применится при показе
                                    HapticsEngine.tick(context, view, settings)
                                    AppIcons.rememberChoice(context.applicationContext, option)
                                    active = option
                                } else if (active != option) {
                                    HapticsEngine.tick(context, view, settings)
                                    val appCtx = context.applicationContext
                                    val act = context as? Activity
                                    active = option
                                    Toast.makeText(
                                        appCtx,
                                        tr("Иконка изменена: {0}", tr(option.title)),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    Handler(Looper.getMainLooper()).postDelayed({
                                        AppIcons.apply(appCtx, option)
                                            .onSuccess { act?.finishAffinity() }
                                            .onFailure {
                                                Toast.makeText(appCtx, tr("Не удалось сменить иконку"), Toast.LENGTH_SHORT).show()
                                            }
                                    }, 160L)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            Modifier.size(58.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (preview != null) {
                                Image(
                                    bitmap = preview,
                                    contentDescription = tr(option.title),
                                    modifier = Modifier
                                        .size(56.dp)
                                        .graphicsLayer {
                                            scaleX = iconScale
                                            scaleY = iconScale
                                        }
                                        .clip(CircleShape)
                                        .border(
                                            width = 1.dp,
                                            color = cs.outlineVariant.copy(alpha = 0.35f),
                                            shape = CircleShape
                                        )
                                )
                            }
                            if (selected) {
                                Box(
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(cs.primary)
                                        .border(1.5.dp, tileBg, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = cs.onPrimary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            tr(option.title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
    ToggleItem(
        Icons.Rounded.VisibilityOff,
        "Скрыть значок приложения",
        "Убрать значок с рабочего стола. Настройки открываются из настроек клавиатуры Android",
        hidden
    ) { hide ->
        HapticsEngine.tick(context, view, settings)
        val appCtx = context.applicationContext
        AppIcons.setHidden(appCtx, hide)
            .onSuccess {
                hidden = hide
                Toast.makeText(
                    appCtx,
                    tr(if (hide) "Значок скрыт. Откройте настройки через Android → Экранная клавиатура" else "Значок снова на рабочем столе"),
                    Toast.LENGTH_LONG
                ).show()
            }
            .onFailure {
                Toast.makeText(appCtx, tr("Не удалось сменить иконку"), Toast.LENGTH_SHORT).show()
            }
    }
}
