package com.expressive.keyboard

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

// ============================================================================
// НАСТРОЙКИ ТЕМЫ
// У каждой темы свои настройки: тема сама объявляет их в "skin" → "options" (выбор текстуры, точки,
// контуры…), а общие (скругление, тени, прозрачность, стекло, анимация, шрифт, акцент) есть у всех.
// Выбор — заплатка JSON поверх оформления, ползунок — «ручка», которая меняет уже разобранное оформление.
// Значения хранятся в настройке "skin_options": { "id темы": { "id настройки": значение } }.
// ============================================================================

enum class OptionType { SLIDER, TOGGLE, CHOICE }

data class SkinOptionChoice(val id: String, val title: String, val patch: JSONObject?)

data class SkinOption(
    val id: String,
    val title: String,
    val type: OptionType,
    val default: Any,
    val min: Float = 0f,
    val max: Float = 1f,
    /** Для ползунков: что меняет (см. ThemeOptions.applyKnob). */
    val knob: String? = null,
    val choices: List<SkinOptionChoice> = emptyList(),
    /** Для переключателей: заплатки во включённом и выключенном положении. */
    val on: JSONObject? = null,
    val off: JSONObject? = null,
    val format: String = "percent"
)

object ThemeOptions {
    const val PREF = "skin_options"
    const val LIQUID_GLASS_ID = "builtin.liquid-glass"
    internal val glassVersion = SkinOption(
        "glassVersion", "Версия Liquid Glass", OptionType.CHOICE, "modern", choices = listOf(
            SkinOptionChoice("modern", "Современная", null),
            SkinOptionChoice("legacy", "Классическая (v11.3.0)", null)
        )
    )

    internal fun isLegacy(plugin: KeyboardPlugin, values: Map<String, Any>): Boolean =
        plugin.legacySkinJson != null && values[glassVersion.id] == "legacy"

    internal fun source(plugin: KeyboardPlugin, values: Map<String, Any>): String? =
        if (isLegacy(plugin, values)) plugin.legacySkinJson else plugin.skinJson

    internal fun declaredValues(plugin: KeyboardPlugin, values: Map<String, Any>): Map<String, Any> =
        if (isLegacy(plugin, values)) values.mapNotNull { (k, v) ->
            when {
                k.startsWith("legacy.") -> k.removePrefix("legacy.") to v
                k == "tint" && v in listOf("milk", "smoke", "accent") && "legacy.tint" !in values -> k to v
                else -> null
            }
        }.toMap() else values

    /** Настройки, объявленные самой темой. */
    fun declared(skinJson: String?): List<SkinOption> {
        val o = skinJson?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyList()
        val arr = o.optJSONArray("options") ?: return emptyList()
        return (0 until minOf(arr.length(), 16)).mapNotNull { i -> runCatching { parseOption(arr.getJSONObject(i)) }.getOrNull() }
    }

    private fun parseOption(o: JSONObject): SkinOption {
        val id = o.getString("id")
        val title = o.optString("title", id)
        return when (o.optString("type").lowercase()) {
            "choice" -> {
                val arr = o.getJSONArray("choices")
                val choices = (0 until arr.length()).map { i ->
                    val c = arr.getJSONObject(i)
                    SkinOptionChoice(c.getString("id"), c.optString("title", c.getString("id")), c.optJSONObject("patch"))
                }
                SkinOption(id, title, OptionType.CHOICE, o.optString("default", choices.firstOrNull()?.id ?: ""), choices = choices)
            }
            "toggle" -> SkinOption(id, title, OptionType.TOGGLE, o.optBoolean("default", false), on = o.optJSONObject("on"), off = o.optJSONObject("off"))
            else -> SkinOption(
                id, title, OptionType.SLIDER, o.optDouble("default", 1.0).toFloat(),
                o.optDouble("min", 0.0).toFloat(), o.optDouble("max", 1.0).toFloat(), o.optString("knob").ifEmpty { null },
                format = o.optString("format", "percent")
            )
        }
    }

    /** Общие настройки, которые есть у любой темы (что-то — только если тема это использует). */
    fun common(skin: KeyboardSkin, forceGlass: Boolean = false): List<SkinOption> = buildList {
        val extras = listOfNotNull(
            skin.popup, skin.panel, skin.buttons,
            skin.dark?.popup, skin.dark?.panel, skin.dark?.buttons
        )
        val all = skin.styles.values + listOfNotNull(skin.dark?.styles?.values).flatten() + extras
        add(SkinOption("radiusScale", "Скругление клавиш в теме", OptionType.SLIDER, 1f, 0f, 2f, "radiusScale"))
        if (all.any { (it.shadow ?: 0f) > 0f || it.material == SkinMaterial.NEUMORPH }) {
            add(SkinOption("shadowScale", "Тени", OptionType.SLIDER, 1f, 0f, 2f, "shadowScale"))
        }
        if (all.any { it.glow != null || it.textGlow != null || it.activeGlow != null }) add(SkinOption("glowScale", "Свечение", OptionType.SLIDER, 1f, 0f, 2f, "glowScale"))
        if (all.any { it.borderWidth != null || it.border != null || it.material == SkinMaterial.OUTLINE }) {
            add(SkinOption("borderScale", "Толщина контура", OptionType.SLIDER, 1f, 0f, 3f, "borderScale"))
        }
        if (forceGlass || skin.usesGlass || skin.dark?.usesGlass == true) {
            val g = all.firstNotNullOfOrNull { it.glass } ?: GlassSpec()
            add(SkinOption("glass.opacity", "Непрозрачность клавиш", OptionType.SLIDER, g.opacity.coerceIn(0.2f, 1f), 0.2f, 1f, "glass.opacity"))
            add(SkinOption("glass.frost", "Матовость клавиш", OptionType.SLIDER, g.frost, 0f, 1f, "glass.frost"))
            add(SkinOption("glass.highlight", "Внутренний блик", OptionType.SLIDER, g.highlight, 0f, 1f, "glass.highlight"))
            add(SkinOption("glass.rim", "Светлый ободок", OptionType.SLIDER, g.rim, 0f, 1f, "glass.rim"))
        }
        add(
            SkinOption(
                "font", "Шрифт в этой теме", OptionType.CHOICE, "auto",
                choices = listOf(
                    SkinOptionChoice("auto", "Авто", null), SkinOptionChoice("theme", "Как в теме", null), SkinOptionChoice("app", "Из настроек", null),
                    SkinOptionChoice("sans", "Системный", null), SkinOptionChoice("inter", "Inter", null),
                    SkinOptionChoice("geist", "Geist", null), SkinOptionChoice("pixel", "Пиксели", null), SkinOptionChoice("tektur", "Tektur", null), SkinOptionChoice("nothing", "Matrix", null),
                    SkinOptionChoice("nothing_sc", "Matrix SC", null), SkinOptionChoice("mono", "Моно", null),
                    SkinOptionChoice("serif", "Serif", null)
                )
            )
        )
        add(SkinOption("hideHints", "Убрать подсказки на клавишах", OptionType.TOGGLE, false))
        add(SkinOption("followAccent", "Красить в мой акцентный цвет", OptionType.TOGGLE, skin.accentPolicy != "locked"))
    }

    // ------------------------------------------------------------------ хранение

    @Volatile private var parsedRaw = ""
    @Volatile private var parsed: Map<String, Map<String, Any>> = emptyMap()

    fun values(settings: KeyboardSettings, skinId: String): Map<String, Any> {
        val raw = settings.skinOptions
        if (raw != parsedRaw) {
            parsed = runCatching {
                val o = JSONObject(raw.ifBlank { "{}" })
                o.keys().asSequence().associateWith { k ->
                    val inner = o.getJSONObject(k)
                    inner.keys().asSequence().associateWith { inner.get(it) }
                }
            }.getOrDefault(emptyMap())
            parsedRaw = raw
        }
        return parsed[skinId].orEmpty()
    }

    fun set(context: android.content.Context, settings: KeyboardSettings, skinId: String, optionId: String, value: Any?) {
        val o = runCatching { JSONObject(settings.skinOptions.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        val inner = o.optJSONObject(skinId) ?: JSONObject()
        if (value == null) inner.remove(optionId) else inner.put(optionId, value)
        if (inner.length() == 0) o.remove(skinId) else o.put(skinId, inner)
        KeyboardPrefs.edit(context) { putString(PREF, o.toString()) }
    }

    fun reset(context: android.content.Context, settings: KeyboardSettings, skinId: String) {
        val o = runCatching { JSONObject(settings.skinOptions.ifBlank { "{}" }) }.getOrDefault(JSONObject())
        o.remove(skinId)
        KeyboardPrefs.edit(context) { putString(PREF, o.toString()) }
    }

    // ------------------------------------------------------------------ применение

    /** Глубокое слияние: объекты сливаются, остальное заменяется. */
    fun merge(base: JSONObject, patch: JSONObject): JSONObject {
        val out = JSONObject(base.toString())
        patch.keys().forEach { k ->
            val pv = patch.get(k)
            val bv = out.opt(k)
            if (pv is JSONObject && bv is JSONObject) out.put(k, merge(bv, pv)) else out.put(k, pv)
        }
        return out
    }

    private data class CacheKey(
        val plugin: KeyboardPlugin, val values: Map<String, Any>, val dark: Boolean, val accent: Int, val accentText: Int, val opacity: Float,
        val useAppFont: Boolean, val cornerRadiusUser: Boolean, val cornerRadiusDp: Float,
        val colorBackground: Int, val colorKey: Int, val colorKeyText: Int, val colorFunc: Int, val colorFuncText: Int,
        val liquidGlass: Boolean
    )

    private val resolveCache = object : LinkedHashMap<CacheKey, KeyboardSkin>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, KeyboardSkin>?): Boolean = size > 32
    }

    /** Оформление с настройками темы, светлое или тёмное, перекрашенное в акцент пользователя. */
    fun resolve(plugin: KeyboardPlugin, settings: KeyboardSettings, dark: Boolean): KeyboardSkin? {
        val base = plugin.skin ?: return null
        val values = values(settings, plugin.id)
        val key = CacheKey(
            plugin, values, dark, settings.userAccent, settings.colorAccentText, settings.keyOpacity,
            settings.fontStyleUser, settings.cornerRadiusUser, settings.cornerRadiusDp,
            settings.colorBackground, settings.colorKey, settings.colorKeyText, settings.colorFunc, settings.colorFuncText,
            settings.liquidGlass
        )
        synchronized(resolveCache) { resolveCache[key] }?.let { return it }
        val result = runCatching { build(plugin, base, values, settings, dark) }.getOrElse { base.forMode(dark) }
        synchronized(resolveCache) { resolveCache[key] = result }
        return result
    }

    fun skinFontToPref(skinFont: String?): String? = when (skinFont?.lowercase()) {
        "sans" -> "SYSTEM"
        "inter" -> "INTER"
        "geist" -> "GEIST"
        "pixel" -> "PIXEL"
        "tektur" -> "TEKTUR"
        "nothing", "matrix" -> "MATRIX"
        "nothing_sc", "matrix_sc" -> "MATRIX_SC"
        "mono", "monospace" -> "MONOSPACE"
        "serif" -> "SERIF"
        "rounded" -> "ROUNDED"
        else -> null
    }

    internal fun build(plugin: KeyboardPlugin, base: KeyboardSkin, values: Map<String, Any>, settings: KeyboardSettings, dark: Boolean): KeyboardSkin {
        val legacy = isLegacy(plugin, values)
        val src = source(plugin, values)
        val declared = declared(src)
        val declaredValues = declaredValues(plugin, values)
        val sourceBase = if (legacy && src != null) SkinParser.parse(JSONObject(src)) else base
        // 1) заплатки выбора и переключателей → новый JSON → разбор
        var json: JSONObject? = null
        for (opt in declared) {
            val v = valueOf(opt, declaredValues)
            val patch = when (opt.type) {
                OptionType.CHOICE -> opt.choices.firstOrNull { it.id == v.toString() }?.patch
                OptionType.TOGGLE -> if (v == true || v.toString() == "true") opt.on else opt.off
                OptionType.SLIDER -> null
            } ?: continue
            json = merge(json ?: JSONObject(src ?: "{}"), patch)
        }
        var skin = (json?.let { SkinParser.parse(it) } ?: sourceBase).forMode(dark)
        if (legacy) skin = skin.mapStyles { st -> st.copy(glass = st.glass?.copy(legacyRim = true)) }
        val forceGlass = settings.liquidGlass && android.os.Build.VERSION.SDK_INT >= 33
        // 2) ручки: свои ползунки темы и общие (смотрим уже пропатченный skin, чтобы контуры/стекло из опций учитывались)
        for (opt in declared) if (opt.type == OptionType.SLIDER && opt.knob != null) {
            val v = sliderValue(opt, declaredValues[opt.id])
            skin = applyKnob(skin, opt.knob, v)
        }
        for (opt in common(skin, forceGlass = forceGlass)) {
            val v = values[opt.id] ?: continue
            skin = when (opt.type) {
                OptionType.SLIDER -> applyKnob(skin, opt.knob ?: continue, sliderValue(opt, v))
                OptionType.CHOICE -> if (opt.id == "font") skin else applyChoice(skin, opt.id, valueOf(opt, values).toString())
                OptionType.TOGGLE -> if (opt.id == "hideHints") {
                    val hide = v == true || v.toString() == "true"
                    skin.mapStyles { it.copy(hideHint = hide) }
                } else skin
            }
        }
        // Если пользователь не включал в теме «Убрать подсказки на клавишах», не глушим глобальную настройку «Подсказки на клавишах»
        val explicitHideHints = values["hideHints"]?.let { it == true || it.toString() == "true" }
        if (explicitHideHints != true) {
            skin = skin.mapStyles { if (it.hideHint == true) it.copy(hideHint = false) else it }
        }
        // Пользовательское скругление из «Размер клавиатуры» действует и на темы
        if (settings.cornerRadiusUser) {
            val userR = settings.cornerRadiusDp
            val radiusScale = (values["radiusScale"] as? Number)?.toFloat() ?: 1f
            val finalR = (userR * radiusScale).coerceIn(0f, 48f)
            skin = skin.copy(styles = skin.styles.mapValues { (_, st) ->
                st.copy(
                    radius = finalR,
                    pressedRadius = st.pressedRadius?.let { (finalR * 1.15f).coerceIn(0f, 48f) },
                    radiusTL = null, radiusTR = null, radiusBL = null, radiusBR = null
                )
            })
        }
        val resolvedFont = resolveFont(skin.font, values["font"] as? String, settings.fontStyleUser)
        skin = skin.copy(
            font = resolvedFont,
            customFont = if (resolvedFont == null && (values["font"] == "app" || settings.fontStyleUser)) null else skin.customFont
        )
        // Ручные цвета из раздела «Цвета» применяются поверх темы (сбрасываются при переключении темы)
        if (settings.colorBackground != 0) {
            val c = Color(settings.colorBackground)
            skin = skin.copy(background = SkinFill.Solid(c), colors = skin.colors + ("background" to settings.colorBackground))
        }
        val rootGlass = skin.styles["*"]?.material == SkinMaterial.GLASS
        if (settings.colorKey != 0 || settings.colorKeyText != 0) {
            val stMap = LinkedHashMap(skin.styles)
            fun patchKey(st: KeyStyle): KeyStyle {
                var out = st
                if (settings.colorKey != 0) {
                    val c = Color(settings.colorKey)
                    val isGlass = out.material == SkinMaterial.GLASS || (rootGlass && out.material == null)
                    out = if (isGlass) {
                        val g = out.glass ?: GlassSpec(specified = 0)
                        out.copy(fill = null, glass = g.copy(tint = c, specified = g.specified or GlassSpec.BIT_TINT))
                    } else out.copy(fill = SkinFill.Solid(c))
                }
                if (settings.colorKeyText != 0) out = out.copy(text = Color(settings.colorKeyText))
                return out
            }
            stMap["*"] = patchKey(stMap["*"] ?: KeyStyle())
            stMap["letter"]?.let { stMap["letter"] = patchKey(it) }
            val cols = HashMap(skin.colors)
            if (settings.colorKey != 0) cols["key"] = settings.colorKey
            if (settings.colorKeyText != 0) cols["keyText"] = settings.colorKeyText
            skin = skin.copy(styles = stMap, colors = cols)
        }
        if (settings.colorFunc != 0 || settings.colorFuncText != 0) {
            val stMap = LinkedHashMap(skin.styles)
            fun patchFunc(st: KeyStyle): KeyStyle {
                var out = st
                if (settings.colorFunc != 0) {
                    val c = Color(settings.colorFunc)
                    val isGlass = out.material == SkinMaterial.GLASS || (rootGlass && out.material == null)
                    out = if (isGlass) {
                        val g = out.glass ?: GlassSpec(specified = 0)
                        out.copy(fill = null, glass = g.copy(tint = c, specified = g.specified or GlassSpec.BIT_TINT))
                    } else out.copy(fill = SkinFill.Solid(c))
                }
                if (settings.colorFuncText != 0) out = out.copy(text = Color(settings.colorFuncText))
                return out
            }
            stMap["func"] = patchFunc(stMap["func"] ?: KeyStyle())
            val cols = HashMap(skin.colors)
            if (settings.colorFunc != 0) cols["func"] = settings.colorFunc
            if (settings.colorFuncText != 0) cols["funcText"] = settings.colorFuncText
            skin = skin.copy(styles = stMap, colors = cols)
        }
        // 3) «Непрозрачность клавиш» из «Цвета и фон» действует на все клавиши темы без двойного затухания
        if (settings.keyOpacity < 0.999f) {
            val a = settings.keyOpacity
            val isRootGlass = skin.styles["*"]?.material == SkinMaterial.GLASS
            skin = skin.copy(styles = skin.styles.mapValues { (sel, st) ->
                val isGlass = st.material == SkinMaterial.GLASS || (isRootGlass && st.material == null)
                if (isGlass) {
                    val g = st.glass
                    when {
                        g != null -> st.copy(glass = g.copy(opacity = g.opacity * a, specified = g.specified or GlassSpec.BIT_OPACITY))
                        sel == "*" -> st.copy(glass = GlassSpec(opacity = a, specified = GlassSpec.BIT_OPACITY))
                        else -> st
                    }
                } else {
                    st.copy(fill = st.fill?.mapColors { c -> c.copy(alpha = c.alpha * a) })
                }
            })
        }
        // 4) акцент пользователя
        val follow = values["followAccent"]?.let { it == true || it.toString() == "true" } ?: (skin.accentPolicy != "locked")
        if (follow && settings.userAccent != 0) skin = recolor(skin, Color(settings.userAccent), settings.colorAccentText)
        return skin
    }

    /**
     * «Жидкое стекло» поверх любой темы (и без темы): клавиши становятся стеклянными линзами. У тем с обычной
     * заливкой заливка становится полупрозрачной, чтобы стекло было видно.
     */
    internal fun withLiquidEffect(skin: KeyboardSkin?, settings: KeyboardSettings): KeyboardSkin? =
        if (settings.liquidGlass && android.os.Build.VERSION.SDK_INT >= 33) liquefy(skin, settings) else skin

    fun liquefy(skin: KeyboardSkin?, settings: KeyboardSettings): KeyboardSkin {
        val a = settings.keyOpacity
        fun liquidRoot(st: KeyStyle?): KeyStyle {
            val s = st ?: KeyStyle()
            val g = s.glass ?: GlassSpec(refraction = 0.5f, dispersion = 0.08f, highlight = 0.6f, rim = 0.7f, opacity = a)
            return if (s.material == SkinMaterial.GLASS) {
                s.copy(glass = g.copy(liquid = 1f, legacyRim = false, specified = g.specified or GlassSpec.BIT_LIQUID))
            } else {
                val op = if ((g.specified and GlassSpec.BIT_OPACITY) != 0) g.opacity else a
                s.copy(
                    material = SkinMaterial.GLASS,
                    glass = g.copy(liquid = 1f, opacity = op, legacyRim = false, specified = g.specified or GlassSpec.BIT_LIQUID or GlassSpec.BIT_OPACITY),
                    fill = s.fill?.mapColors { it.copy(alpha = it.alpha * 0.4f) },
                    pressedFill = s.pressedFill
                )
            }
        }
        if (skin == null) {
            return KeyboardSkin(styles = mapOf("*" to liquidRoot(null)), windowBlur = 36f)
        }
        val styles = LinkedHashMap(skin.styles)
        styles["*"] = liquidRoot(styles["*"])
        for (k in styles.keys.toList()) if (k != "*") {
            val s = styles[k] ?: continue
            // Дочерние селекторы (letter, shift, func и т.д.) наследуют material=GLASS и GlassSpec (opacity, frost, highlight, rim) от "*"!
            // Не штампуем на них новый GlassSpec с ALL_FIELDS — иначе перетираются все ползунки пользователя на буквах.
            styles[k] = when {
                s.material == SkinMaterial.GLASS && s.glass != null ->
                    s.copy(glass = s.glass.copy(liquid = 1f, legacyRim = false, specified = s.glass.specified or GlassSpec.BIT_LIQUID))
                s.glass != null ->
                    s.copy(
                        material = SkinMaterial.GLASS,
                        glass = s.glass.copy(liquid = 1f, legacyRim = false, specified = s.glass.specified or GlassSpec.BIT_LIQUID),
                        fill = s.fill?.mapColors { it.copy(alpha = it.alpha * 0.4f) }
                    )
                else ->
                    s.copy(
                        material = null,
                        glass = null,
                        fill = s.fill?.mapColors { it.copy(alpha = it.alpha * 0.4f) }
                    )
            }
        }
        return skin.copy(styles = styles, windowBlur = skin.windowBlur ?: 36f)
    }

    private fun applyChoice(skin: KeyboardSkin, id: String, v: String): KeyboardSkin = when (id) {
        "press" -> if (v == "theme") skin else {
            val effect = PressEffect.entries.firstOrNull { it.name.equals(v, true) } ?: return skin
            skin.mapStyles { it.copy(press = effect) }
        }
        else -> skin
    }

    internal fun resolveFont(theme: String?, choice: String?, explicitAppFont: Boolean): String? = when (choice) {
        "app" -> null
        "theme" -> theme
        "sans", "inter", "geist", "pixel", "tektur", "nothing", "nothing_sc", "mono", "serif" -> choice
        else -> if (explicitAppFont) null else theme
    }

    fun applyKnob(skin: KeyboardSkin, knob: String, v: Float): KeyboardSkin = when (knob) {
        "radiusScale" -> {
            fun scaleR(r: Float?): Float? = r?.let { if (it <= 0.01f && v > 1f) (v - 1f) * 12f else it * v }
            skin.mapStyles { s ->
                s.copy(
                    radius = scaleR(s.radius),
                    pressedRadius = scaleR(s.pressedRadius),
                    radiusTL = scaleR(s.radiusTL),
                    radiusTR = scaleR(s.radiusTR),
                    radiusBL = scaleR(s.radiusBL),
                    radiusBR = scaleR(s.radiusBR)
                )
            }.let {
                if (it.styles["*"]?.radius == null && v != 1f) {
                    it.copy(styles = it.styles + ("*" to ((it.styles["*"] ?: KeyStyle()).copy(radius = 12f * v))))
                } else it
            }
        }
        "shadowScale" -> skin.mapStyles { s ->
            val sh = s.shadow ?: if (s.material == SkinMaterial.NEUMORPH) 7f else null
            s.copy(
                shadow = sh?.let { (it * v).coerceIn(0f, 24f) },
                shadowX = s.shadowX?.let { it * v },
                shadowY = s.shadowY?.let { it * v }
            )
        }
        "glowScale" -> skin.mapStyles { s ->
            s.copy(
                glow = s.glow?.let { it.copy(alpha = (it.alpha * v).coerceIn(0f, 1f)) },
                textGlow = s.textGlow?.let { it.copy(alpha = (it.alpha * v).coerceIn(0f, 1f)) },
                activeGlow = s.activeGlow?.let { it.copy(alpha = (it.alpha * v).coerceIn(0f, 1f)) }
            )
        }
        "borderScale" -> {
            val rootHasBw = skin.styles["*"]?.borderWidth != null || skin.styles["*"]?.material == SkinMaterial.OUTLINE || skin.styles["*"]?.border != null
            val zero = v <= 0.001f
            val mapped = skin.copy(
                styles = skin.styles.mapValues { (sel, s) ->
                    if (zero) {
                        if (sel == "*" || s.borderWidth != null || s.border != null || s.material == SkinMaterial.OUTLINE) {
                            s.copy(borderWidth = 0f)
                        } else s
                    } else {
                        val bw = s.borderWidth ?: when {
                            s.material == SkinMaterial.OUTLINE -> 1.5f
                            s.border != null && (sel == "*" || !rootHasBw) -> 1f
                            else -> null
                        }
                        s.copy(borderWidth = bw?.let { (it * v).coerceIn(0f, 8f) })
                    }
                },
                popup = skin.popup?.let { p ->
                    val bw = p.borderWidth ?: if (p.border != null) 1f else null
                    p.copy(borderWidth = if (zero) 0f else bw?.let { (it * v).coerceIn(0f, 8f) })
                },
                panel = skin.panel?.let { p ->
                    val bw = p.borderWidth ?: if (p.border != null) 1f else null
                    p.copy(borderWidth = if (zero) 0f else bw?.let { (it * v).coerceIn(0f, 8f) })
                },
                buttons = skin.buttons?.let { p ->
                    val bw = p.borderWidth ?: if (p.border != null) 1f else null
                    p.copy(borderWidth = if (zero) 0f else bw?.let { (it * v).coerceIn(0f, 8f) })
                }
            )
            if (zero && mapped.styles["*"] == null) {
                mapped.copy(styles = mapped.styles + ("*" to KeyStyle(borderWidth = 0f)))
            } else mapped
        }
        "keyAlpha" -> {
            val isRootGlass = skin.styles["*"]?.material == SkinMaterial.GLASS
            skin.copy(
                styles = skin.styles.mapValues { (sel, s) ->
                    val isGlass = s.material == SkinMaterial.GLASS || (isRootGlass && s.material == null)
                    if (isGlass) {
                        val g = s.glass
                        when {
                            g != null -> s.copy(glass = g.copy(opacity = g.opacity * v, specified = g.specified or GlassSpec.BIT_OPACITY))
                            sel == "*" -> s.copy(glass = GlassSpec(opacity = v, specified = GlassSpec.BIT_OPACITY))
                            else -> s
                        }
                    } else {
                        s.copy(fill = s.fill?.mapColors { c -> c.copy(alpha = c.alpha * v) })
                    }
                },
                keyAlpha = v
            )
        }
        "windowBlur" -> skin.copy(windowBlur = v)
        else -> if (knob.startsWith("glass.")) {
            val field = knob.removePrefix("glass.")
            fun patchGlass(g: GlassSpec): GlassSpec = when (field) {
                "frost" -> g.copy(frost = v, specified = g.specified or GlassSpec.BIT_FROST)
                "grain" -> g.copy(grain = v, specified = g.specified or GlassSpec.BIT_GRAIN)
                "refraction" -> g.copy(refraction = v, specified = g.specified or GlassSpec.BIT_REFRACTION)
                "highlight" -> g.copy(highlight = v, specified = g.specified or GlassSpec.BIT_HIGHLIGHT)
                "rim" -> g.copy(rim = v, specified = g.specified or GlassSpec.BIT_RIM)
                "dispersion" -> g.copy(dispersion = v, specified = g.specified or GlassSpec.BIT_DISPERSION)
                "opacity" -> g.copy(opacity = v, specified = g.specified or GlassSpec.BIT_OPACITY)
                "blur" -> g.copy(blur = v, specified = g.specified or GlassSpec.BIT_BLUR)
                else -> g
            }
            val baseRoot = skin.styles["*"] ?: KeyStyle()
            val ensuredRoot = if (baseRoot.glass == null) baseRoot.copy(glass = patchGlass(GlassSpec(specified = 0))) else baseRoot.copy(glass = patchGlass(baseRoot.glass))
            skin.copy(
                styles = skin.styles.mapValues { (sel, s) ->
                    if (sel == "*") ensuredRoot
                    else s.glass?.let { s.copy(glass = patchGlass(it)) } ?: s
                } + ("*" to ensuredRoot),
                popup = skin.popup?.let { s -> s.glass?.let { s.copy(glass = patchGlass(it)) } ?: s },
                panel = skin.panel?.let { s -> s.glass?.let { s.copy(glass = patchGlass(it)) } ?: s },
                buttons = skin.buttons?.let { s -> s.glass?.let { s.copy(glass = patchGlass(it)) } ?: s }
            )
        } else skin
    }

    // ------------------------------------------------------------------ акцент

    /**
     * Перекраска в акцент: цвета темы близкие по оттенку к её акценту (Enter, подсветка, свечение) получают
     * оттенок и насыщенность акцента пользователя; яркость и прозрачность остаются — светлые и тёмные места
     * темы сохраняются. Серые и почти белые/чёрные цвета не меняются.
     */
    fun recolor(skin: KeyboardSkin, accent: Color, accentText: Int): KeyboardSkin {
        val onAcc = Color(onAccent(accent, accentText))
        val t = hsl(accent)
        val from = skin.colors["accent"]?.let { Color(it) }
        val f = from?.let(::hsl)
        // цвета, близкие по оттенку к акценту темы (подсветка, свечение, контуры, след свайпа), получают оттенок акцента
        val near: (Color) -> Color = near@{ c ->
            if (f == null || f[1] < 0.12f) return@near c
            val h = hsl(c)
            val d = abs(((h[0] - f[0] + 540f) % 360f) - 180f)
            if (h[1] < 0.18f || h[2] < 0.06f || h[2] > 0.97f || d > 38f) c
            else {
                h[0] = (t[0] + (h[0] - f[0]) + 360f) % 360f
                h[1] = (h[1] * (t[1] / max(f[1], 0.05f))).coerceIn(0f, 1f)
                // яркость тянется к акценту настолько же, насколько этот цвет был близок к акценту темы
                h[2] = (h[2] + (t[2] - f[2]) * (1f - d / 38f)).coerceIn(0.02f, 0.98f)
                Color(ColorUtils.HSLToColor(h)).copy(alpha = c.alpha)
            }
        }
        var out = skin.mapColors(near, mapColorsMap = false)
        out = out.copy(styles = recolorEnter(out.styles, accent, onAcc), dark = out.dark?.let { d -> d.copy(styles = recolorEnter(d.styles, accent, onAcc)) })
        val colors = skin.colors.mapValues { (k, v) -> if (k == "accent" || k == "accentText") v else near(Color(v)).toArgb() }
        // акцент должен быть заметен не только на Enter: значки кнопок меню и микрофона, главная подсказка
        // и след свайпа — тоже акцентом (читаемым на своём фоне). Раньше в большинстве тем они оставались
        // цветами темы, и смена акцента почти не была видна
        val bg = skin.colors["background"]?.let { Color(it) }
        fun on(fill: SkinFill?): Color? {
            val f = fill?.primary ?: return bg
            if (f.alpha > 0.85f || bg == null) return f.copy(alpha = 1f)
            return Color(ColorUtils.compositeColors(f.toArgb(), bg.copy(alpha = 1f).toArgb()))
        }
        val buttons = out.buttons?.let { b -> b.copy(text = readable(accent, on(b.fill)), textGlow = b.textGlow?.let { accent.copy(alpha = it.alpha) }) }
        val chips = out.chips?.let { c -> c.copy(pressedText = readable(accent, if (c.material == SkinMaterial.NONE) bg else on(c.pressedFill ?: c.fill))) }
        return out.copy(
            colors = colors + ("accent" to accent.toArgb()) + ("accentText" to onAcc.toArgb()),
            buttons = buttons,
            chips = chips,
            trail = accent.copy(alpha = 0.85f),
            trailGlow = out.trailGlow?.let { accent.copy(alpha = it.alpha) }
        )
    }

    /** Акцент, подправленный по яркости, чтобы читался на фоне bg (контраст не меньше 2.6). */
    private fun readable(accent: Color, bg: Color?): Color {
        if (bg == null) return accent
        val b = bg.toArgb()
        if (ColorUtils.calculateContrast(accent.copy(alpha = 1f).toArgb(), b) >= 2.6) return accent
        val toward = if (bg.luminance() < 0.5f) Color.White else Color.Black
        var t = 0.15f
        while (t < 0.9f) {
            val c = androidx.compose.ui.graphics.lerp(accent, toward, t)
            if (ColorUtils.calculateContrast(c.copy(alpha = 1f).toArgb(), b) >= 2.6) return c
            t += 0.15f
        }
        return androidx.compose.ui.graphics.lerp(accent, toward, 0.9f)
    }

    private fun hsl(c: Color): FloatArray = FloatArray(3).also { ColorUtils.colorToHSL(c.toArgb(), it) }

    private fun saturated(c: Color): Boolean {
        val h = hsl(c)
        return h[1] >= 0.18f && h[2] in 0.06f..0.97f
    }

    /**
     * Enter — главная акцентная клавиша, он перекрашивается всегда: цветной (в том числе градиент и узор)
     * получает оттенок акцента с сохранением переходов, серый (Samsung, Nothing без красного) — заливку акцентом.
     * Раньше перекрашивались только цвета, близкие к акценту темы, и во многих темах Enter оставался прежним.
     */
    private fun recolorEnter(styles: Map<String, KeyStyle>, accent: Color, onAcc: Color): Map<String, KeyStyle> {
        // своего стиля у Enter нет, а у всех клавиш есть заливка — без отдельного стиля Enter был бы как буквы
        val st = styles["enter"] ?: styles["*"]?.takeIf { it.fill != null }?.let { KeyStyle() } ?: return styles
        val fill = st.fill
        val base = fill?.primary
        val recolored = if (base != null && saturated(base)) {
            val f = hsl(base)
            val t = hsl(accent)
            val shift: (Color) -> Color = { c ->
                if (!saturated(c)) c else {
                    val h = hsl(c)
                    h[0] = (t[0] + (h[0] - f[0]) + 720f) % 360f
                    h[1] = (h[1] * (t[1] / max(f[1], 0.05f))).coerceIn(0f, 1f)
                    h[2] = (h[2] + (t[2] - f[2])).coerceIn(0.03f, 0.97f)
                    Color(ColorUtils.HSLToColor(h)).copy(alpha = c.alpha)
                }
            }
            st.copy(
                fill = fill.mapColors(shift),
                pressedFill = st.pressedFill?.mapColors(shift),
                activeFill = st.activeFill?.mapColors(shift),
                glow = st.glow?.let(shift),
                activeGlow = st.activeGlow?.let(shift),
                border = st.border?.mapColors(shift),
                activeBorder = st.activeBorder?.mapColors(shift),
                shadowColor = st.shadowColor?.let(shift),
                textGlow = st.textGlow?.let(shift),
                text = if (st.text != null && saturated(st.text)) shift(st.text) else onAcc,
                activeText = st.activeText?.let { if (saturated(it)) shift(it) else onAcc }
            )
        } else {
            val alpha = base?.alpha ?: 1f
            st.copy(
                fill = SkinFill.Solid(accent.copy(alpha = max(alpha, 0.85f))),
                pressedFill = SkinFill.Solid(androidx.compose.ui.graphics.lerp(accent, onAcc, 0.2f)),
                text = onAcc, pressedText = onAcc
            )
        }
        return styles + ("enter" to recolored)
    }

    private fun onAccent(accent: Color, user: Int): Int =
        if (user != 0) user else if (accent.luminance() > 0.5f) 0xFF111318.toInt() else 0xFFFFFFFF.toInt()

    // ------------------------------------------------------------------ для экрана настроек

    internal fun sliderValue(opt: SkinOption, value: Any?): Float =
        (value as? Number)?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(opt.min, opt.max) ?: (opt.default as Float)

    fun valueOf(opt: SkinOption, values: Map<String, Any>): Any {
        val saved = values[opt.id] ?: return opt.default
        return when (opt.type) {
            OptionType.SLIDER -> sliderValue(opt, saved)
            OptionType.CHOICE -> saved.takeIf { v -> opt.choices.any { it.id == v } } ?: opt.default
            OptionType.TOGGLE -> saved
        }
    }

    fun format(opt: SkinOption, v: Float): String = when (opt.format) {
        "dp" -> "${v.toInt()} dp"
        "x" -> String.format("×%.1f", v)
        "int" -> "${v.roundToInt()}"
        else -> "${(v * 100).toInt()}%"
    }

    fun exportValues(values: Map<String, Any>): JSONObject = JSONObject().apply { values.forEach { (k, v) -> put(k, v) } }

    @Suppress("unused")
    private fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }
}

/**
 * Автообновление встроенных тем после обновления приложения.
 * Хранит слепок настроек каждой встроенной темы (JSON, опции, скругление, форму, размытие).
 * Если в новой версии приложения встроенная тема изменилась, все её изменившиеся параметры
 * автоматически приводятся к значениям новой версии, не затрагивая остальные пользовательские настройки.
 */
object ThemeSync {
    private const val PREF_SNAPSHOTS = "theme_sync_snapshots"
    private const val EXPRESSIVE_ID = "builtin.expressive"

    /** Встроенные темы, обновившиеся в текущем релизе (для пользователей, обновляющихся с версий до появления слепков). */
    private val LEGACY_UPDATED_THEMES = setOf(
        "builtin.liquid-glass",
        "builtin.nothing",
        "builtin.neon",
        "builtin.neumorph",
        "builtin.classic",
        "builtin.samsung"
    )

    /** Визуальные ручки, завязанные на геометрию/материал темы — при изменении скина сбрасываются на новые значения. */
    private val VISUAL_KNOBS = setOf(
        "radiusScale", "shadowScale", "glowScale", "borderScale",
        "glass.opacity", "glass.frost", "glass.highlight", "glass.rim",
        "glass.grain", "glass.refraction", "glass.dispersion"
    )

    internal data class ThemeSnapshot(
        val id: String,
        val skinHash: String,
        val corner: Float?,
        val shapeId: String?,
        val windowBlur: String?,
        val options: Map<String, String>
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("skinHash", skinHash)
            corner?.let { put("corner", it.toDouble()) }
            shapeId?.let { put("shape", it) }
            windowBlur?.let { put("windowBlur", it) }
            put("options", JSONObject().apply { options.forEach { (k, v) -> put(k, v) } })
        }

        companion object {
            fun fromJson(id: String, o: JSONObject): ThemeSnapshot {
                val optsObj = o.optJSONObject("options")
                val opts = LinkedHashMap<String, String>()
                optsObj?.keys()?.forEach { k -> opts[k] = optsObj.optString(k) }
                return ThemeSnapshot(
                    id = id,
                    skinHash = o.optString("skinHash"),
                    corner = if (o.has("corner")) o.optDouble("corner").toFloat() else null,
                    shapeId = if (o.has("shape")) o.optString("shape") else null,
                    windowBlur = if (o.has("windowBlur")) o.optString("windowBlur") else null,
                    options = opts
                )
            }
        }
    }

    internal data class SyncDiff(
        val skinOptionsToRemove: Map<String, Set<String>>,
        val newCorner: Float? = null,
        val newShape: ExpressiveShapePreset? = null,
        val newWindowBlur: String? = null
    ) {
        val hasChanges: Boolean
            get() = skinOptionsToRemove.isNotEmpty() || newCorner != null || newShape != null || newWindowBlur != null
    }

    private fun sha256(text: String): String = runCatching {
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }.getOrElse { text.hashCode().toString() }

    private fun optionFingerprint(opt: SkinOption): String {
        val raw = buildString {
            append(opt.type.name).append('|').append(opt.default).append('|')
            append(opt.min).append('|').append(opt.max).append('|').append(opt.knob.orEmpty()).append('|')
            opt.choices.forEach { c -> append(c.id).append('=').append(c.patch?.toString().orEmpty()).append(';') }
            append('|').append(opt.on?.toString().orEmpty()).append('|').append(opt.off?.toString().orEmpty())
        }
        return sha256(raw)
    }

    internal fun buildSnapshot(plugin: KeyboardPlugin?, design: DesignStyle?): ThemeSnapshot {
        val id = plugin?.id ?: EXPRESSIVE_ID
        val skinHash = sha256(plugin?.skinJson.orEmpty())
        val opts = LinkedHashMap<String, String>()
        if (plugin != null) {
            for (opt in ThemeOptions.declared(plugin.skinJson)) opts[opt.id] = optionFingerprint(opt)
            if (plugin.legacySkinJson != null) {
                opts[ThemeOptions.glassVersion.id] = optionFingerprint(ThemeOptions.glassVersion)
                for (opt in ThemeOptions.declared(plugin.legacySkinJson)) opts["legacy.${opt.id}"] = optionFingerprint(opt)
            }
            plugin.skin?.let { s ->
                for (opt in ThemeOptions.common(s)) opts[opt.id] = optionFingerprint(opt)
            }
        }
        val blur = if (design == DesignStyle.GLASS) "THEME" else ""
        return ThemeSnapshot(
            id = id,
            skinHash = skinHash,
            corner = design?.corner,
            shapeId = design?.shape?.id,
            windowBlur = blur,
            options = opts
        )
    }

    /** Чистая функция расчёта изменений: сравнивает прошлые и новые слепки тем с текущими настройками. */
    internal fun computeDiff(
        previous: Map<String, ThemeSnapshot>?,
        current: Map<String, ThemeSnapshot>,
        activeSkinId: String,
        activeWindowBlur: String,
        savedSkinOptions: Map<String, Set<String>>,
        isExistingUserUpgrade: Boolean
    ): SyncDiff {
        val activeKey = activeSkinId.ifEmpty { EXPRESSIVE_ID }
        val toRemove = LinkedHashMap<String, MutableSet<String>>()
        var newCorner: Float? = null
        var newShape: ExpressiveShapePreset? = null
        var newWindowBlur: String? = null

        if (previous == null) {
            if (!isExistingUserUpgrade) return SyncDiff(emptyMap())
            // Первый запуск после обновления со старой версии (без сохранённых слепков)
            for (id in LEGACY_UPDATED_THEMES) {
                val curr = current[id] ?: continue
                val savedKeys = savedSkinOptions[id].orEmpty()
                val drop = savedKeys.filter { k ->
                    k !in curr.options || k in VISUAL_KNOBS || (k != "followAccent" && k != "hideHints" && k != "font")
                }.toMutableSet()
                if (drop.isNotEmpty()) toRemove[id] = drop
                if (activeKey == id) {
                    val design = DesignStyle.entries.firstOrNull { it.skin == id }
                    if (design != null) {
                        newCorner = design.corner
                        newShape = design.shape
                        if (design == DesignStyle.GLASS && activeWindowBlur == "OFF") newWindowBlur = "THEME"
                    }
                }
            }
            return SyncDiff(toRemove, newCorner, newShape, newWindowBlur)
        }

        for ((id, curr) in current) {
            val prev = previous[id] ?: continue
            if (prev == curr) continue

            val skinChanged = prev.skinHash != curr.skinHash
            val savedKeys = savedSkinOptions[id].orEmpty()
            val drop = LinkedHashSet<String>()
            for (k in savedKeys) {
                val prevOpt = prev.options[k]
                val currOpt = curr.options[k]
                when {
                    currOpt == null -> drop += k                         // опция удалена в новой версии
                    id == ThemeOptions.LIQUID_GLASS_ID -> Unit         // допустимость значений проверяет сама тема
                    prevOpt != currOpt -> drop += k                      // опция изменилась (дефолт, выбор, патч)
                    skinChanged && k in VISUAL_KNOBS -> drop += k        // скин переработан — визуальные ползунки к новым
                }
            }
            if (drop.isNotEmpty()) toRemove[id] = drop

            if (activeKey == id) {
                val design = DesignStyle.entries.firstOrNull { (it.skin.ifEmpty { EXPRESSIVE_ID }) == id }
                if (design != null) {
                    if (prev.corner != curr.corner) newCorner = design.corner
                    if (prev.shapeId != curr.shapeId) newShape = design.shape
                    if (prev.windowBlur != curr.windowBlur && curr.windowBlur == "THEME" && activeWindowBlur == "OFF") {
                        newWindowBlur = "THEME"
                    }
                }
            }
        }
        return SyncDiff(toRemove, newCorner, newShape, newWindowBlur)
    }

    fun syncBuiltInUpdates(context: android.content.Context, loadedPlugins: List<KeyboardPlugin>) {
        runCatching {
            val app = context.applicationContext
            KeyboardPrefs.ensureInit(app)
            val settings = KeyboardPrefs.current(app)
            val sp = app.getSharedPreferences(PluginRepository.PREFS, android.content.Context.MODE_PRIVATE)
            val storedRaw = sp.getString(PREF_SNAPSHOTS, null)

            val previous: Map<String, ThemeSnapshot>? = storedRaw?.let { raw ->
                runCatching {
                    val o = JSONObject(raw)
                    o.keys().asSequence().associateWith { k -> ThemeSnapshot.fromJson(k, o.getJSONObject(k)) }
                }.getOrNull()
            }

            val current = LinkedHashMap<String, ThemeSnapshot>()
            current[EXPRESSIVE_ID] = buildSnapshot(null, DesignStyle.EXPRESSIVE)
            val byId = loadedPlugins.filter { it.builtIn && it.skin != null }.associateBy { it.id }
            for (d in DesignStyle.entries) {
                if (d.skin.isEmpty()) continue
                val p = byId[d.skin] ?: continue
                current[p.id] = buildSnapshot(p, d)
            }
            for ((id, p) in byId) {
                if (id !in current) current[id] = buildSnapshot(p, null)
            }

            val skinOptsObj = runCatching { JSONObject(settings.skinOptions.ifBlank { "{}" }) }.getOrDefault(JSONObject())
            val savedKeysMap = LinkedHashMap<String, Set<String>>()
            skinOptsObj.keys().forEach { skinId ->
                val inner = skinOptsObj.optJSONObject(skinId) ?: return@forEach
                savedKeysMap[skinId] = inner.keys().asSequence().toSet()
            }

            val existingUser = settings.skinPlugin.isNotEmpty() || settings.skinOptions.isNotBlank() ||
                sp.getStringSet("known_builtins", emptySet())?.isNotEmpty() == true

            val diff = computeDiff(
                previous = previous,
                current = current,
                activeSkinId = settings.skinPlugin,
                activeWindowBlur = settings.windowBlur,
                savedSkinOptions = savedKeysMap,
                isExistingUserUpgrade = existingUser
            )

            if (diff.hasChanges) {
                var skinOptsChanged = false
                for ((skinId, keys) in diff.skinOptionsToRemove) {
                    val inner = skinOptsObj.optJSONObject(skinId) ?: continue
                    for (k in keys) {
                        if (inner.has(k)) {
                            inner.remove(k)
                            skinOptsChanged = true
                        }
                    }
                    if (inner.length() == 0) skinOptsObj.remove(skinId) else skinOptsObj.put(skinId, inner)
                }
                KeyboardPrefs.edit(app) {
                    if (skinOptsChanged) putString(ThemeOptions.PREF, skinOptsObj.toString())
                    diff.newCorner?.let { putFloat("corner_radius_dp", it) }
                    diff.newShape?.let { shape ->
                        putString("accent_shape_preset", shape.id)
                        putInt("wave_count", shape.defaultWaves)
                        putFloat("wave_amplitude_percent", shape.defaultAmplitude)
                    }
                    diff.newWindowBlur?.let { putString("window_blur", it) }
                }
            }

            val nextRaw = JSONObject().apply { current.forEach { (id, snap) -> put(id, snap.toJson()) } }.toString()
            if (nextRaw != storedRaw) {
                sp.edit().putString(PREF_SNAPSHOTS, nextRaw).apply()
            }
        }
    }
}
