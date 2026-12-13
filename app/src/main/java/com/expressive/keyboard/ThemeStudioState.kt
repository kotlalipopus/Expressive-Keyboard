package com.expressive.keyboard

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ============================================================================
// THEME STUDIO STATE ENGINE
// Реактивное состояние студии тем: дерево слоёв, стек отмены/повтора (Undo/Redo),
// цветовые переменные ($var), световые орбы, генератор палитр + извлечение цветов
// из фото, копирование/вставка стилей, конструктор опций, ассеты и экспорт .json/.zip.
// ============================================================================

sealed interface StudioTarget {
    data object Background : StudioTarget
    data object Orbs : StudioTarget
    data class KeyGroup(val selector: String) : StudioTarget
    data object Popup : StudioTarget
    data object Chips : StudioTarget
    data object Buttons : StudioTarget
    data object Panel : StudioTarget
    data object Trail : StudioTarget
}

fun StudioTarget.jsonPath(): List<String> = when (this) {
    StudioTarget.Background -> listOf("keyboard")
    StudioTarget.Orbs -> listOf("keyboard")
    is StudioTarget.KeyGroup -> listOf("keys", selector)
    StudioTarget.Popup -> listOf("popup")
    StudioTarget.Chips -> listOf("chips")
    StudioTarget.Buttons -> listOf("buttons")
    StudioTarget.Panel -> listOf("panel")
    StudioTarget.Trail -> listOf("keyboard")
}

fun StudioTarget.displayTitle(): String = when (this) {
    StudioTarget.Background -> tr("Фон клавиатуры")
    StudioTarget.Orbs -> tr("Световые орбы")
    StudioTarget.Popup -> tr("Всплывашка")
    StudioTarget.Chips -> tr("Подсказки")
    StudioTarget.Buttons -> tr("Кнопки панели")
    StudioTarget.Panel -> tr("Панели")
    StudioTarget.Trail -> tr("След свайпа")
    is StudioTarget.KeyGroup -> when {
        selector == "*" -> tr("Все клавиши")
        selector == "letter" -> tr("Буквы")
        selector == "digit" -> tr("Цифры")
        selector == "punct" -> tr("Знаки")
        selector == "func" -> tr("Служебные")
        selector == "shift" -> tr("Shift")
        selector == "backspace" -> tr("Стереть")
        selector == "mode" -> tr("?123")
        selector == "globe" -> tr("Язык")
        selector == "emoji" -> tr("Эмодзи")
        selector == "space" -> tr("Пробел")
        selector == "enter" -> tr("Enter")
        selector.startsWith("row:") -> {
            val idx = selector.removePrefix("row:")
            val label = idx.toIntOrNull()?.plus(1)?.toString() ?: idx
            tr("Ряд {0}", label)
        }
        selector.startsWith("key:") -> tr("Клавиша «{0}»", selector.removePrefix("key:"))
        selector.startsWith("keys:") -> tr("Клавиши: {0}", selector.removePrefix("keys:"))
        selector.startsWith("enter:") -> tr("Enter ({0})", selector.removePrefix("enter:"))
        else -> selector
    }
}

enum class StudioPreviewMode(val label: String) {
    NORMAL("Обычная"),
    SHIFT("Shift"),
    SYMBOLS("?123"),
    POPUP("Popup"),
    PANEL("Панель"),
    TRAIL("Свайп")
}

enum class StudioCanvasMode(val label: String) {
    SELECT("Выбор"),
    TEST("Тест"),
    DRAG_ORBS("Орбы")
}

enum class StudioTab(val label: String) {
    LAYERS("Слои"),
    PALETTE("Палитра"),
    INSPECTOR("Свойства"),
    MEDIA("Фон"),
    MOTION("Эффекты"),
    OPTIONS("Опции"),
    CODE("Код")
}

enum class PaletteHarmony(val id: String, val title: String, val subtitle: String) {
    MATERIAL_YOU("material", "Material You", "Мягкие тональные поверхности"),
    NEON_CYBER("neon", "Неон / Кибер", "Глубокая база, контуры и свечение"),
    GLASS_AIR("glass", "Стекло", "Полупрозрачные линзы и блики"),
    PASTEL("pastel", "Пастель", "Нежные светлые оттенки"),
    MONOCHROME("mono", "Монохром", "Строгий минимализм с одним акцентом"),
    AMOLED("amoled", "AMOLED", "Чистый чёрный и высокий контраст")
}

data class EditableOrb(
    val color: String,
    val x: Float,
    val y: Float,
    val r: Float
)

data class EditableOption(
    val id: String,
    val title: String,
    val type: String,
    val defaultVal: Any,
    val min: Float = 0f,
    val max: Float = 1f,
    val knob: String = "",
    val format: String = "percent",
    val onPatchJson: String = "",
    val offPatchJson: String = ""
)

internal fun studioColorHex(argb: Int): String {
    val a = (argb ushr 24) and 0xFF
    return if (a == 0xFF) String.format(Locale.US, "#%06X", argb and 0xFFFFFF)
    else String.format(Locale.US, "#%08X", argb)
}

object ThemeStudio {
    private const val MAX_HISTORY = 40
    private const val MAX_ORBS = 12
    private const val MAX_OPTIONS = 16

    var json by mutableStateOf("")
        private set
    var editDark by mutableStateOf(false)
    var selectedTarget by mutableStateOf<StudioTarget>(StudioTarget.KeyGroup("*"))
    var activeTab by mutableStateOf(StudioTab.LAYERS)
    var previewMode by mutableStateOf(StudioPreviewMode.NORMAL)
    var canvasMode by mutableStateOf(StudioCanvasMode.TEST)
    var selectedOrbIndex by mutableIntStateOf(-1)
    var canvasExpanded by mutableStateOf(false)
    var dirty by mutableStateOf(false)
    var copiedStyle by mutableStateOf<JSONObject?>(null)
    var copiedStyleLabel by mutableStateOf<String?>(null)

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var undoCount by mutableIntStateOf(0)
        private set
    var redoCount by mutableIntStateOf(0)
        private set

    private val undoStack = ArrayDeque<String>(MAX_HISTORY)
    private val redoStack = ArrayDeque<String>(MAX_HISTORY)
    private var draftOptions: Map<String, Any> = emptyMap()

    private val varExprRegex = Regex("^\\$([A-Za-z_][A-Za-z0-9_-]*)(.*)$")
    private val varModRegex = Regex("([@+\\-])((?:\\d+(?:\\.\\d+)?|\\.\\d+))(%?)")
    private val validVarNameRegex = Regex("^[A-Za-z_][A-Za-z0-9_-]{0,31}$")
    private val TRAIL_FIELDS = setOf("trail", "trailWidth", "trailGlow")
    private val BACKGROUND_FIELDS = setOf("background", "image", "windowBlur", "blurTint", "edge", "grain", "corner")

    // =========================================================================
    // 1. LIFECYCLE & UNDO / REDO
    // =========================================================================

    fun start(o: JSONObject, options: Map<String, Any> = emptyMap(), initialDark: Boolean = false) {
        cachedRootJson = null
        cachedRootObj = null
        json = o.toString()
        draftOptions = options
        editDark = initialDark
        selectedTarget = StudioTarget.KeyGroup("*")
        activeTab = StudioTab.PALETTE
        previewMode = StudioPreviewMode.NORMAL
        canvasMode = StudioCanvasMode.TEST
        selectedOrbIndex = -1
        canvasExpanded = false
        dirty = false
        undoStack.clear()
        redoStack.clear()
        syncHistoryFlags()
    }

    /** Применяет свойство сразу ко всем клавишам (`keys.*`) и снимает конфликтующие переопределения на дочерних группах. */
    fun setAllKeysValue(field: String, value: Any?, glassField: Boolean = false, recordUndo: Boolean = true) = update(recordUndo) { o ->
        val keys = target(o, listOf("keys"), create = value != null) ?: return@update
        val star = keys.optJSONObject("*") ?: if (value != null) JSONObject().also { keys.put("*", it) } else return@update
        val childGroups = listOf("letter", "digit", "punct", "func", "shift", "backspace", "mode", "globe", "emoji", "space", "enter")
        if (glassField) {
            val g = star.optJSONObject("glass") ?: if (value != null) JSONObject().also { star.put("glass", it) } else null
            if (value == null) g?.remove(field) else g?.put(field, value)
            if (g != null && g.length() == 0) star.remove("glass")
            for (sel in childGroups) {
                val child = keys.optJSONObject(sel) ?: continue
                val cg = child.optJSONObject("glass") ?: continue
                cg.remove(field)
                if (cg.length() == 0) child.remove("glass")
            }
        } else {
            if (value == null) star.remove(field) else star.put(field, value)
            if (field == "radius") {
                listOf("radiusTL", "radiusTR", "radiusBL", "radiusBR", "pressedRadius").forEach { star.remove(it) }
            }
            for (sel in childGroups) {
                val child = keys.optJSONObject(sel) ?: continue
                child.remove(field)
                if (field == "radius") {
                    listOf("radiusTL", "radiusTR", "radiusBL", "radiusBR", "pressedRadius").forEach { child.remove(it) }
                }
            }
        }
    }

    /** Переключает материал всех клавиш (обычный / стекло / контур / неоморфизм) с сохранением аккуратных значений. */
    fun setAllKeysMaterial(material: String) = update(true) { o ->
        val keys = target(o, listOf("keys"), create = true) ?: return@update
        val star = keys.optJSONObject("*") ?: JSONObject().also { keys.put("*", it) }
        star.put("material", material)
        if (material == "glass") {
            val g = star.optJSONObject("glass") ?: JSONObject().also { star.put("glass", it) }
            if (!g.has("opacity")) g.put("opacity", 0.85)
            if (!g.has("highlight")) g.put("highlight", 0.7)
            if (!g.has("rim")) g.put("rim", 0.7)
            if (!g.has("refraction")) g.put("refraction", 0.5)
            val kb = target(o, listOf("keyboard"), create = true)
            if (kb != null && !kb.has("windowBlur")) kb.put("windowBlur", 28)
        } else if (material == "outline") {
            if (!star.has("borderWidth") || star.optDouble("borderWidth", 0.0) <= 0.0) {
                star.put("borderWidth", 1.5)
            }
        } else if (material == "neumorph") {
            if (!star.has("shadow") || star.optDouble("shadow", 0.0) <= 0.0) {
                star.put("shadow", 6)
            }
        }
        val childGroups = listOf("letter", "digit", "punct", "func", "shift", "backspace", "mode", "globe", "emoji", "space", "enter")
        for (sel in childGroups) {
            val child = keys.optJSONObject(sel) ?: continue
            child.remove("material")
            if (material != "glass") child.remove("glass")
        }
    }

    /** Сохраняет текущее состояние в стек отмены перед серией плавных правок (ползунок, перетаскивание орба). */
    fun recordCheckpoint() {
        if (json.isNotEmpty()) pushUndo(json)
    }

    fun update(recordUndo: Boolean = true, block: (JSONObject) -> Unit) {
        val prev = json
        val o = runCatching { JSONObject(prev) }.getOrDefault(JSONObject())
        block(o)
        val next = o.toString()
        if (next == prev) return
        if (recordUndo && prev.isNotEmpty()) pushUndo(prev)
        cachedRootJson = next
        cachedRootObj = o
        json = next
        dirty = true
    }

    fun replaceRawJson(newJson: String) {
        if (newJson == json) return
        if (json.isNotEmpty()) pushUndo(json)
        json = newJson
        dirty = true
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        val prev = undoStack.removeLast()
        if (json.isNotEmpty()) {
            while (redoStack.size >= MAX_HISTORY) redoStack.removeFirst()
            redoStack.addLast(json)
        }
        json = prev
        dirty = true
        syncHistoryFlags()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        val next = redoStack.removeLast()
        if (json.isNotEmpty()) {
            while (undoStack.size >= MAX_HISTORY) undoStack.removeFirst()
            undoStack.addLast(json)
        }
        json = next
        dirty = true
        syncHistoryFlags()
    }

    private fun pushUndo(snapshot: String) {
        if (undoStack.lastOrNull() == snapshot) return
        while (undoStack.size >= MAX_HISTORY) undoStack.removeFirst()
        undoStack.addLast(snapshot)
        redoStack.clear()
        syncHistoryFlags()
    }

    private fun syncHistoryFlags() {
        undoCount = undoStack.size
        redoCount = redoStack.size
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    // =========================================================================
    // 2. JSON PATH & INHERITANCE HELPERS
    // =========================================================================

    // Кэшируем распарсенный JSONObject по строке json, чтобы 20+ чтений в Инспекторе и Canvas
    // не парсили весь JSON (включая base64-картинки) заново на каждый тик ползунка.
    @Volatile private var cachedRootJson: String? = null
    @Volatile private var cachedRootObj: JSONObject? = null

    fun root(): JSONObject {
        val cur = json
        if (cur === cachedRootJson) cachedRootObj?.let { return it }
        val parsed = runCatching { JSONObject(cur) }.getOrDefault(JSONObject())
        cachedRootJson = cur
        cachedRootObj = parsed
        return parsed
    }

    fun target(o: JSONObject, path: List<String>, create: Boolean, dark: Boolean = editDark): JSONObject? {
        var cur = o.optJSONObject("skin") ?: if (create) JSONObject().also { o.put("skin", it) } else return null
        if (dark) cur = cur.optJSONObject("dark") ?: if (create) JSONObject().also { cur.put("dark", it) } else return null
        for (p in path) {
            cur = cur.optJSONObject(p) ?: if (create) JSONObject().also { cur.put(p, it) } else return null
        }
        return cur
    }

    fun get(path: List<String>, field: String): Any? =
        target(root(), path, false)?.opt(field)?.takeIf { it != JSONObject.NULL }

    /** Значение из светлой версии при редактировании тёмной. */
    fun inherited(path: List<String>, field: String): Any? =
        if (editDark) target(root(), path, false, dark = false)?.opt(field)?.takeIf { it != JSONObject.NULL } else null

    /** Значение, унаследованное группой клавиш от родительского селектора ("func" / "letter" / "enter" -> "*"), в т.ч. для вложенных путей (glass, pressAnim…). */
    fun inheritedFromStar(path: List<String>, field: String): Any? {
        if (path.size < 2 || path[0] != "keys" || path[1] == "*") return null
        val r = root()
        val tail = path.drop(2)
        for (parent in parentSelectors(path[1])) {
            val parentPath = listOf("keys", parent) + tail
            val ownParent = target(r, parentPath, false, dark = editDark)?.opt(field)?.takeIf { it != JSONObject.NULL }
            if (ownParent != null) return ownParent
            if (editDark) {
                val lightParent = target(r, parentPath, false, dark = false)?.opt(field)?.takeIf { it != JSONObject.NULL }
                if (lightParent != null) return lightParent
            }
        }
        return null
    }

    fun effective(path: List<String>, field: String): Any? = get(path, field) ?: inherited(path, field)

    fun effectiveWithCascade(path: List<String>, field: String): Any? =
        get(path, field) ?: inherited(path, field) ?: inheritedFromStar(path, field)

    fun set(path: List<String>, field: String, value: Any?, recordUndo: Boolean = true) = update(recordUndo) { o ->
        val t = target(o, path, create = value != null) ?: return@update
        if (value == null) t.remove(field) else t.put(field, value)
    }

    fun removeNode(path: List<String>) {
        if (path.isEmpty()) return
        update { o ->
            val parent = target(o, path.dropLast(1), false) ?: return@update
            parent.remove(path.last())
        }
    }

    fun overrideCount(path: List<String>, dark: Boolean = editDark): Int {
        val node = target(root(), path, false, dark) ?: return 0
        var count = 0
        val it = node.keys()
        while (it.hasNext()) {
            val k = it.next()
            if (node.opt(k) != JSONObject.NULL) count++
        }
        return count
    }

    fun overrideCount(target: StudioTarget, dark: Boolean = editDark): Int = when (target) {
        StudioTarget.Orbs -> orbs(dark).size
        StudioTarget.Trail -> {
            val node = target(root(), listOf("keyboard"), false, dark) ?: return 0
            TRAIL_FIELDS.count { k -> node.has(k) && node.opt(k) != JSONObject.NULL }
        }
        StudioTarget.Background -> {
            val node = target(root(), listOf("keyboard"), false, dark) ?: return 0
            BACKGROUND_FIELDS.count { k -> node.has(k) && node.opt(k) != JSONObject.NULL }
        }
        else -> overrideCount(target.jsonPath(), dark)
    }

    /** Все объявленные селекторы клавиш (в светлой и тёмной версиях). */
    fun keySelectors(dark: Boolean = editDark): List<String> {
        val result = LinkedHashSet<String>()
        val r = root()
        target(r, listOf("keys"), false, dark = false)?.keys()?.forEach { result += it }
        if (dark) target(r, listOf("keys"), false, dark = true)?.keys()?.forEach { result += it }
        return result.toList()
    }

    private fun parentSelectors(selector: String): List<String> = when {
        selector in setOf("shift", "backspace", "mode", "globe", "emoji") -> listOf("func", "*")
        selector in setOf("digit", "punct") -> listOf("letter", "*")
        selector.startsWith("key:") || selector.startsWith("keys:") -> listOf("letter", "*")
        selector.startsWith("enter:") -> listOf("enter", "*")
        selector == "*" -> emptyList()
        else -> listOf("*")
    }

    // =========================================================================
    // 3. COLOR VARIABLES (skin.vars) CRUD
    // =========================================================================

    fun ownVarsMap(dark: Boolean = editDark): Map<String, String> {
        val obj = target(root(), listOf("vars"), false, dark) ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        obj.keys().forEach { k ->
            val v = obj.optString(k).trim()
            if (v.isNotEmpty()) out[k] = v
        }
        return out
    }

    fun varsMap(dark: Boolean = editDark): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out.putAll(ownVarsMap(dark = false))
        if (dark) out.putAll(ownVarsMap(dark = true))
        return out
    }

    fun setVar(name: String, hexColor: String) {
        val clean = name.trim().removePrefix("$")
        if (clean.isEmpty() || !validVarNameRegex.matches(clean)) return
        val value = hexColor.trim()
        if (value.isEmpty()) return
        update { o ->
            target(o, listOf("vars"), true, editDark)?.put(clean, value)
            // Поддерживаем совместимость с skin.colors / skin.dark.colors, если токен соответствует системному слоту
            val colorSlot = when {
                clean == "bg" -> "background"
                clean in PluginParser.COLOR_KEYS -> clean
                else -> null
            }
            if (colorSlot != null) {
                val resolved = resolveColorToken(value, extractVars(o, editDark), 0)
                if (resolved != null) {
                    val colors = target(o, listOf("colors"), create = true, dark = editDark)
                    colors?.put(colorSlot, studioColorHex(resolved))
                }
            }
        }
    }

    fun deleteVar(name: String) {
        val clean = name.trim().removePrefix("$")
        if (clean.isEmpty()) return
        update { o ->
            val skin = o.optJSONObject("skin") ?: return@update
            val vars = target(o, listOf("vars"), false, editDark) ?: return@update
            if (!vars.has(clean)) return@update

            val lightVars = extractVars(o, dark = false)
            val darkVars = extractVars(o, dark = true)
            val lightVarsObj = skin.optJSONObject("vars")
            val darkObj = skin.optJSONObject("dark")
            val darkVarsObj = darkObj?.optJSONObject("vars")

            if (!editDark) {
                inlineVarReferences(skin, clean, lightVars, skipKey = "dark")
                if (darkObj != null && (darkVarsObj == null || !darkVarsObj.has(clean))) {
                    inlineVarReferences(darkObj, clean, darkVars)
                }
            } else {
                if (darkObj != null && (lightVarsObj == null || !lightVarsObj.has(clean))) {
                    inlineVarReferences(darkObj, clean, darkVars)
                }
            }

            vars.remove(clean)
            if (vars.length() == 0) target(o, emptyList(), false, editDark)?.remove("vars")
        }
    }

    private fun inlineVarReferences(node: Any, varName: String, vars: Map<String, String>, skipKey: String? = null) {
        val matchPrefix = Regex("^\\$" + Regex.escape(varName) + "(?=$|[@+\\-])")
        when (node) {
            is JSONObject -> {
                val keys = node.keys().asSequence().toList()
                for (k in keys) {
                    if (k == skipKey) continue
                    val v = node.opt(k)
                    when (v) {
                        is String -> {
                            val trimmed = v.trim()
                            if (matchPrefix.containsMatchIn(trimmed)) {
                                val resolved = resolveColorToken(trimmed, vars, 0)
                                    ?: resolveColorToken("\$$varName", vars, 0)
                                if (resolved != null) {
                                    node.put(k, studioColorHex(resolved))
                                }
                            }
                        }
                        is JSONObject, is JSONArray -> inlineVarReferences(v, varName, vars, skipKey = null)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val v = node.opt(i)
                    when (v) {
                        is String -> {
                            val trimmed = v.trim()
                            if (matchPrefix.containsMatchIn(trimmed)) {
                                val resolved = resolveColorToken(trimmed, vars, 0)
                                    ?: resolveColorToken("\$$varName", vars, 0)
                                if (resolved != null) {
                                    node.put(i, studioColorHex(resolved))
                                }
                            }
                        }
                        is JSONObject, is JSONArray -> inlineVarReferences(v, varName, vars, skipKey = null)
                    }
                }
            }
        }
    }

    fun renameVar(oldName: String, newName: String) {
        val oldClean = oldName.trim().removePrefix("$")
        val newClean = newName.trim().removePrefix("$")
        if (oldClean.isEmpty() || newClean.isEmpty() || oldClean == newClean) return
        if (!validVarNameRegex.matches(newClean)) return
        val tokenRegex = Regex("^\\$" + Regex.escape(oldClean) + "(?=$|[@+\\-])")
        update { o ->
            val skin = o.optJSONObject("skin") ?: return@update
            fun renameKey(varsObj: JSONObject?) {
                if (varsObj != null && varsObj.has(oldClean)) {
                    val v = varsObj.opt(oldClean)
                    varsObj.remove(oldClean)
                    if (v != null && v != JSONObject.NULL) varsObj.put(newClean, v)
                }
            }
            renameKey(skin.optJSONObject("vars"))
            renameKey(skin.optJSONObject("dark")?.optJSONObject("vars"))
            replaceVarReferences(skin, tokenRegex, "\$$newClean")
        }
    }

    /** Разрешает #HEX или выражение токена ("$var", "$var@50%", "$var+15%", "$var-20%") в ARGB для отображения. */
    fun resolveDisplayColor(raw: Any?): Int? = when (raw) {
        null, JSONObject.NULL -> null
        is Number -> raw.toInt()
        is String -> resolveColorToken(raw, varsMap(editDark), 0)
        is JSONObject -> {
            val arr = raw.optJSONArray("colors")
            if (arr != null && arr.length() > 0) resolveDisplayColor(arr.opt(0))
            else resolveDisplayColor(raw.opt("color"))
        }
        is JSONArray -> if (raw.length() > 0) resolveDisplayColor(raw.opt(0)) else null
        else -> null
    }

    private fun extractVars(o: JSONObject, dark: Boolean): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        target(o, listOf("vars"), false, dark = false)?.let { v ->
            v.keys().forEach { k -> v.optString(k).trim().takeIf { it.isNotEmpty() }?.let { out[k] = it } }
        }
        if (dark) {
            target(o, listOf("vars"), false, dark = true)?.let { v ->
                v.keys().forEach { k -> v.optString(k).trim().takeIf { it.isNotEmpty() }?.let { out[k] = it } }
            }
        }
        return out
    }

    private fun resolveColorToken(raw: String, vars: Map<String, String>, depth: Int): Int? {
        if (depth > 6) return null
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (!s.startsWith("$")) return PluginParser.parseColor(s)
        val m = varExprRegex.matchEntire(s) ?: return null
        val varName = m.groupValues[1]
        val rest = m.groupValues[2].trim()
        val baseRaw = vars[varName] ?: return null
        var argb = resolveColorToken(baseRaw, vars, depth + 1) ?: return null
        if (rest.isEmpty()) return argb

        var cursor = 0
        val matches = varModRegex.findAll(rest).toList()
        if (matches.isEmpty()) return null
        for (mod in matches) {
            if (mod.range.first != cursor) return null
            cursor = mod.range.last + 1
            val op = mod.groupValues[1]
            val numStr = mod.groupValues[2]
            val hasPercent = mod.groupValues[3] == "%"
            val num = numStr.toFloatOrNull() ?: return null
            argb = when (op) {
                "@" -> {
                    val alphaFrac = if (!hasPercent && num <= 1f && numStr.contains('.')) num else num / 100f
                    val a = (alphaFrac.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
                    (a shl 24) or (argb and 0x00FFFFFF)
                }
                "+", "-" -> {
                    val a = (argb ushr 24) and 0xFF
                    val hsl = FloatArray(3)
                    ColorUtils.colorToHSL(argb, hsl)
                    val delta = (num / 100f) * if (op == "+") 1f else -1f
                    hsl[2] = (hsl[2] + delta).coerceIn(0f, 1f)
                    val rgb = ColorUtils.HSLToColor(hsl) and 0x00FFFFFF
                    (a shl 24) or rgb
                }
                else -> return null
            }
        }
        if (cursor != rest.length) return null
        return argb
    }

    private fun replaceVarReferences(node: Any, tokenRegex: Regex, replacement: String) {
        when (node) {
            is JSONObject -> {
                val keys = node.keys().asSequence().toList()
                for (k in keys) {
                    val v = node.opt(k)
                    when (v) {
                        is String -> {
                            val trimmed = v.trim()
                            if (tokenRegex.containsMatchIn(trimmed)) {
                                node.put(k, tokenRegex.replace(trimmed, Regex.escapeReplacement(replacement)))
                            }
                        }
                        is JSONObject, is JSONArray -> replaceVarReferences(v, tokenRegex, replacement)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val v = node.opt(i)
                    when (v) {
                        is String -> {
                            val trimmed = v.trim()
                            if (tokenRegex.containsMatchIn(trimmed)) {
                                node.put(i, tokenRegex.replace(trimmed, Regex.escapeReplacement(replacement)))
                            }
                        }
                        is JSONObject, is JSONArray -> replaceVarReferences(v, tokenRegex, replacement)
                    }
                }
            }
        }
    }

    // =========================================================================
    // 4. AMBIENT ORBS (keyboard.orbs) CRUD
    // =========================================================================

    fun orbsInherited(dark: Boolean = editDark): Boolean {
        if (!dark) return false
        val darkKb = target(root(), listOf("keyboard"), false, dark = true)
        return darkKb == null || !darkKb.has("orbs")
    }

    fun orbs(dark: Boolean = editDark): List<EditableOrb> {
        val r = root()
        val kb = target(r, listOf("keyboard"), false, dark)
        val arr = when {
            kb != null && kb.has("orbs") -> kb.optJSONArray("orbs")
            dark -> target(r, listOf("keyboard"), false, dark = false)?.optJSONArray("orbs")
            else -> null
        } ?: return emptyList()
        return (0 until min(arr.length(), MAX_ORBS)).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            EditableOrb(
                color = o.optString("color").ifBlank { "#554F6BFF" },
                x = o.optDouble("x", 0.5).toFloat().coerceIn(-0.5f, 1.5f),
                y = o.optDouble("y", 0.5).toFloat().coerceIn(-0.5f, 1.5f),
                r = o.optDouble("r", 0.35).toFloat().coerceIn(0.02f, 2f)
            )
        }
    }

    fun addOrb(color: String = "#554F6BFF", x: Float = 0.5f, y: Float = 0.5f, r: Float = 0.45f) {
        update { o ->
            val arr = ensureMutableOrbsArray(o)
            if (arr.length() >= MAX_ORBS) return@update
            arr.put(orbToJson(color, x, y, r))
            selectedOrbIndex = arr.length() - 1
        }
    }

    fun updateOrb(
        index: Int,
        color: String? = null,
        x: Float? = null,
        y: Float? = null,
        r: Float? = null,
        recordUndo: Boolean = true
    ) {
        update(recordUndo) { o ->
            val arr = ensureMutableOrbsArray(o)
            if (index !in 0 until arr.length()) return@update
            val item = arr.optJSONObject(index) ?: return@update
            color?.let { item.put("color", it) }
            x?.let { item.put("x", round3(it.coerceIn(-0.5f, 1.5f))) }
            y?.let { item.put("y", round3(it.coerceIn(-0.5f, 1.5f))) }
            r?.let { item.put("r", round3(it.coerceIn(0.02f, 2f))) }
        }
    }

    fun duplicateOrb(index: Int) {
        update { o ->
            val arr = ensureMutableOrbsArray(o)
            if (index !in 0 until arr.length() || arr.length() >= MAX_ORBS) return@update
            val src = arr.optJSONObject(index) ?: return@update
            val nx = (src.optDouble("x", 0.5).toFloat() + 0.08f).coerceIn(0f, 1f)
            val ny = (src.optDouble("y", 0.5).toFloat() + 0.08f).coerceIn(0f, 1f)
            val nr = src.optDouble("r", 0.45).toFloat().coerceIn(0.02f, 2f)
            val nc = src.optString("color").ifBlank { "#554F6BFF" }
            arr.put(orbToJson(nc, nx, ny, nr))
            selectedOrbIndex = arr.length() - 1
        }
    }

    fun removeOrb(index: Int) {
        update { o ->
            val arr = ensureMutableOrbsArray(o)
            if (index !in 0 until arr.length()) return@update
            val next = JSONArray()
            for (i in 0 until arr.length()) {
                if (i != index) next.put(arr.get(i))
            }
            val kb = target(o, listOf("keyboard"), true, editDark)!!
            if (next.length() == 0 && !editDark) kb.remove("orbs") else kb.put("orbs", next)
            selectedOrbIndex = when {
                next.length() == 0 -> -1
                selectedOrbIndex == index -> min(index, next.length() - 1)
                selectedOrbIndex > index -> selectedOrbIndex - 1
                else -> selectedOrbIndex
            }
        }
    }

    fun clearOrbs() {
        update { o ->
            val kb = target(o, listOf("keyboard"), editDark, editDark) ?: return@update
            if (editDark) kb.put("orbs", JSONArray()) else kb.remove("orbs")
            selectedOrbIndex = -1
        }
    }

    private fun ensureMutableOrbsArray(o: JSONObject): JSONArray {
        val kb = target(o, listOf("keyboard"), true, editDark)!!
        if (kb.has("orbs")) {
            return kb.optJSONArray("orbs") ?: JSONArray().also { kb.put("orbs", it) }
        }
        val arr = if (editDark) {
            val lightArr = target(o, listOf("keyboard"), false, dark = false)?.optJSONArray("orbs")
            if (lightArr != null) JSONArray(lightArr.toString()) else JSONArray()
        } else {
            JSONArray()
        }
        kb.put("orbs", arr)
        return arr
    }

    private fun orbToJson(color: String, x: Float, y: Float, r: Float): JSONObject = JSONObject()
        .put("color", color)
        .put("x", round3(x.coerceIn(-0.5f, 1.5f)))
        .put("y", round3(y.coerceIn(-0.5f, 1.5f)))
        .put("r", round3(r.coerceIn(0.02f, 2f)))

    private fun round3(v: Float): Double = (v * 1000f).roundToInt() / 1000.0

    // =========================================================================
    // 5. STYLE COPY / PASTE & LIGHT <-> DARK SYNC
    // =========================================================================

    fun copyStyle(path: List<String>, label: String) {
        val r = root()
        val node = target(r, path, false, editDark)
            ?: if (editDark) target(r, path, false, dark = false) else null
        if (node == null || node.length() == 0) return
        copiedStyle = JSONObject(node.toString())
        copiedStyleLabel = label
    }

    fun pasteStyle(path: List<String>) {
        val style = copiedStyle ?: return
        update { o ->
            val t = target(o, path, true, editDark) ?: return@update
            val existingKeys = t.keys().asSequence().toList()
            for (k in existingKeys) t.remove(k)
            val copy = JSONObject(style.toString())
            copy.keys().forEach { k -> t.put(k, copy.get(k)) }
        }
    }

    fun copyLightToDark(invertLightness: Boolean = false) {
        update { o ->
            val skin = o.optJSONObject("skin") ?: return@update
            val darkCopy = JSONObject()
            skin.keys().forEach { k ->
                if (k != "dark" && k != "options") {
                    darkCopy.put(k, deepCloneJsonValue(skin.get(k)))
                }
            }
            if (invertLightness) {
                invertJsonColorsForDark(darkCopy, parentKey = "")
            }
            skin.put("dark", darkCopy)
        }
    }

    fun copyDarkToLight() {
        update { o ->
            val skin = o.optJSONObject("skin") ?: return@update
            val dark = skin.optJSONObject("dark") ?: return@update
            dark.keys().forEach { k ->
                if (k == "dark" || k == "options") return@forEach
                val dv = deepCloneJsonValue(dark.get(k))
                val lv = skin.opt(k)
                if (dv is JSONObject && lv is JSONObject) {
                    skin.put(k, ThemeOptions.merge(lv, dv))
                } else {
                    skin.put(k, dv)
                }
            }
        }
    }

    private fun deepCloneJsonValue(v: Any): Any = when (v) {
        is JSONObject -> JSONObject(v.toString())
        is JSONArray -> JSONArray(v.toString())
        else -> v
    }

    private fun invertJsonColorsForDark(node: Any, parentKey: String) {
        when (node) {
            is JSONObject -> {
                val keys = node.keys().asSequence().toList()
                for (k in keys) {
                    val v = node.opt(k)
                    when (v) {
                        is String -> {
                            val trimmed = v.trim()
                            if (trimmed.startsWith("#")) {
                                PluginParser.parseColor(trimmed)?.let { argb ->
                                    node.put(k, invertArgbForDark(argb, k))
                                }
                            }
                        }
                        is JSONObject, is JSONArray -> invertJsonColorsForDark(v, k)
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val v = node.opt(i)
                    when (v) {
                        is String -> {
                            val trimmed = v.trim()
                            if (trimmed.startsWith("#")) {
                                PluginParser.parseColor(trimmed)?.let { argb ->
                                    node.put(i, invertArgbForDark(argb, parentKey))
                                }
                            }
                        }
                        is JSONObject, is JSONArray -> invertJsonColorsForDark(v, parentKey)
                    }
                }
            }
        }
    }

    private fun invertArgbForDark(argb: Int, fieldName: String): String {
        val alpha = (argb ushr 24) and 0xFF
        val lower = fieldName.lowercase(Locale.US)
        if ("shadow" in lower) {
            val boostedAlpha = (alpha * 1.6f).roundToInt().coerceIn(72, 160)
            return studioColorHex((boostedAlpha shl 24) or 0x000000)
        }
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        val h = hsl[0]
        var s = hsl[1]
        var l = hsl[2]
        when {
            // Насыщенный акцент: сохраняем оттенок, делаем его ярче и читаемее на тёмном фоне
            s >= 0.45f && l in 0.22f..0.72f -> {
                l = (l + 0.14f).coerceIn(0.48f, 0.78f)
                s = (s * 0.90f).coerceIn(0f, 1f)
            }
            // Светлые поверхности (фон, клавиши, чипы) -> глубокие тёмные тона
            l >= 0.72f -> {
                l = ((1f - l) * 0.75f + 0.06f).coerceIn(0.05f, 0.28f)
                s = (s * 0.65f).coerceAtMost(0.28f)
            }
            // Тёмный текст -> чистый светлый текст
            l <= 0.28f -> {
                l = (1f - l).coerceIn(0.84f, 0.96f)
                s = (s * 0.35f).coerceAtMost(0.18f)
            }
            // Средние нейтральные тона
            else -> {
                l = (1f - l).coerceIn(0.16f, 0.84f)
            }
        }
        val rgb = ColorUtils.HSLToColor(floatArrayOf(h, s, l)) and 0x00FFFFFF
        return studioColorHex((alpha shl 24) or rgb)
    }

    // =========================================================================
    // 6. SMART PALETTE GENERATOR & PHOTO COLOR EXTRACTION
    // =========================================================================

    private data class ModePalette(
        val bg: String,
        val surface: String,
        val key: String,
        val keyText: String,
        val func: String,
        val funcText: String,
        val accent: String,
        val accentText: String,
        val border: String,
        val glow: String,
        val shadow: String
    ) {
        fun varsJson(): JSONObject = JSONObject()
            .put("bg", bg)
            .put("surface", surface)
            .put("key", key)
            .put("keyText", keyText)
            .put("func", func)
            .put("funcText", funcText)
            .put("accent", accent)
            .put("accentText", accentText)
            .put("border", border)
            .put("glow", glow)

        fun colorsJson(): JSONObject = JSONObject()
            .put("background", bg)
            .put("key", key)
            .put("keyText", keyText)
            .put("func", func)
            .put("funcText", funcText)
            .put("accent", accent)
            .put("accentText", accentText)
    }

    fun applyGeneratedPalette(seedArgb: Int, harmony: PaletteHarmony, useVariables: Boolean = true) {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(seedArgb, hsl)
        val h = ((hsl[0] % 360f) + 360f) % 360f
        val sat = hsl[1].coerceIn(0.28f, 0.92f)
        val analog = (h + 42f) % 360f
        val triadic = (h + 120f) % 360f

        val (light, dark) = when (harmony) {
            PaletteHarmony.MATERIAL_YOU -> Pair(
                ModePalette(
                    bg = hslHex(h, 0.16f, 0.94f),
                    surface = hslHex(h, 0.18f, 0.89f),
                    key = hslHex(h, 0.14f, 0.99f),
                    keyText = hslHex(h, 0.18f, 0.13f),
                    func = hslHex(h, 0.26f, 0.85f),
                    funcText = hslHex(h, 0.24f, 0.18f),
                    accent = hslHex(h, sat.coerceIn(0.48f, 0.86f), 0.42f),
                    accentText = "#FFFFFF",
                    border = hslHex(h, 0.20f, 0.78f, 0.55f),
                    glow = hslHex(h, sat, 0.50f, 0.28f),
                    shadow = "#22000000"
                ),
                ModePalette(
                    bg = hslHex(h, 0.16f, 0.08f),
                    surface = hslHex(h, 0.18f, 0.13f),
                    key = hslHex(h, 0.15f, 0.18f),
                    keyText = hslHex(h, 0.14f, 0.92f),
                    func = hslHex(h, 0.22f, 0.13f),
                    funcText = hslHex(h, 0.18f, 0.84f),
                    accent = hslHex(h, (sat * 0.88f).coerceIn(0.45f, 0.85f), 0.72f),
                    accentText = hslHex(h, 0.35f, 0.12f),
                    border = hslHex(h, 0.20f, 0.30f, 0.50f),
                    glow = hslHex(h, sat, 0.65f, 0.36f),
                    shadow = "#59000000"
                )
            )
            PaletteHarmony.NEON_CYBER -> Pair(
                ModePalette(
                    bg = hslHex(h, 0.22f, 0.93f),
                    surface = hslHex(h, 0.24f, 0.88f),
                    key = hslHex(h, 0.18f, 0.98f),
                    keyText = hslHex(h, 0.48f, 0.16f),
                    func = hslHex(analog, 0.24f, 0.89f),
                    funcText = hslHex(h, 0.72f, 0.32f),
                    accent = hslHex(h, 0.96f, 0.46f),
                    accentText = "#FFFFFF",
                    border = hslHex(h, 0.92f, 0.50f, 0.85f),
                    glow = hslHex(h, 0.96f, 0.50f, 0.55f),
                    shadow = hslHex(h, 0.60f, 0.30f, 0.22f)
                ),
                ModePalette(
                    bg = hslHex(h, 0.34f, 0.055f),
                    surface = hslHex(h, 0.32f, 0.095f),
                    key = hslHex(h, 0.30f, 0.11f, 0.88f),
                    keyText = hslHex(h, 0.32f, 0.95f),
                    func = hslHex(analog, 0.34f, 0.13f, 0.90f),
                    funcText = hslHex(h, 0.95f, 0.72f),
                    accent = hslHex(h, 0.98f, 0.56f),
                    accentText = "#080A10",
                    border = hslHex(h, 0.98f, 0.58f, 0.92f),
                    glow = hslHex(h, 0.98f, 0.56f, 0.75f),
                    shadow = "#70000000"
                )
            )
            PaletteHarmony.GLASS_AIR -> Pair(
                ModePalette(
                    bg = hslHex(h, 0.30f, 0.88f),
                    surface = hslHex(h, 0.24f, 0.95f, 0.68f),
                    key = "#99FFFFFF",
                    keyText = hslHex(h, 0.22f, 0.13f),
                    func = hslHex(h, 0.30f, 0.93f, 0.56f),
                    funcText = hslHex(h, 0.24f, 0.18f),
                    accent = hslHex(h, sat.coerceIn(0.55f, 0.90f), 0.48f),
                    accentText = "#FFFFFF",
                    border = "#A8FFFFFF",
                    glow = hslHex(h, sat, 0.60f, 0.40f),
                    shadow = "#20000000"
                ),
                ModePalette(
                    bg = hslHex(h, 0.30f, 0.08f),
                    surface = hslHex(h, 0.24f, 0.16f, 0.62f),
                    key = "#3BFFFFFF",
                    keyText = "#F6F8FF",
                    func = hslHex(h, 0.26f, 0.22f, 0.46f),
                    funcText = "#E3E9FF",
                    accent = hslHex(h, sat.coerceIn(0.60f, 0.92f), 0.64f),
                    accentText = "#0A0C14",
                    border = "#55FFFFFF",
                    glow = hslHex(h, sat, 0.66f, 0.50f),
                    shadow = "#52000000"
                )
            )
            PaletteHarmony.PASTEL -> Pair(
                ModePalette(
                    bg = hslHex(h, 0.40f, 0.93f),
                    surface = hslHex(analog, 0.36f, 0.90f),
                    key = hslHex(h, 0.30f, 0.985f),
                    keyText = hslHex(h, 0.32f, 0.24f),
                    func = hslHex(analog, 0.44f, 0.86f),
                    funcText = hslHex(analog, 0.38f, 0.26f),
                    accent = hslHex(h, 0.64f, 0.66f),
                    accentText = hslHex(h, 0.42f, 0.16f),
                    border = hslHex(h, 0.38f, 0.84f, 0.62f),
                    glow = hslHex(h, 0.58f, 0.72f, 0.35f),
                    shadow = "#1E000000"
                ),
                ModePalette(
                    bg = hslHex(h, 0.24f, 0.12f),
                    surface = hslHex(analog, 0.22f, 0.16f),
                    key = hslHex(h, 0.24f, 0.20f),
                    keyText = hslHex(h, 0.36f, 0.92f),
                    func = hslHex(analog, 0.28f, 0.17f),
                    funcText = hslHex(analog, 0.38f, 0.88f),
                    accent = hslHex(h, 0.62f, 0.76f),
                    accentText = hslHex(h, 0.34f, 0.14f),
                    border = hslHex(h, 0.30f, 0.34f, 0.55f),
                    glow = hslHex(h, 0.58f, 0.75f, 0.35f),
                    shadow = "#54000000"
                )
            )
            PaletteHarmony.MONOCHROME -> Pair(
                ModePalette(
                    bg = "#EFEFEF",
                    surface = "#E4E4E4",
                    key = "#FFFFFF",
                    keyText = "#111111",
                    func = "#DCDCDC",
                    funcText = "#222222",
                    accent = hslHex(h, sat.coerceIn(0.68f, 0.95f), 0.45f),
                    accentText = "#FFFFFF",
                    border = "#CFD1D6",
                    glow = hslHex(h, sat, 0.50f, 0.25f),
                    shadow = "#1C000000"
                ),
                ModePalette(
                    bg = "#121212",
                    surface = "#1B1B1B",
                    key = "#222222",
                    keyText = "#F4F4F4",
                    func = "#181818",
                    funcText = "#CCCCCC",
                    accent = hslHex(h, sat.coerceIn(0.68f, 0.95f), 0.62f),
                    accentText = "#0E0E0E",
                    border = "#353535",
                    glow = hslHex(h, sat, 0.60f, 0.30f),
                    shadow = "#55000000"
                )
            )
            PaletteHarmony.AMOLED -> Pair(
                ModePalette(
                    bg = "#F7F8FA",
                    surface = "#EBEEF3",
                    key = "#FFFFFF",
                    keyText = "#090A0D",
                    func = "#E2E5EC",
                    funcText = "#14171F",
                    accent = hslHex(h, sat.coerceIn(0.72f, 0.96f), 0.44f),
                    accentText = "#FFFFFF",
                    border = "#CFD4DF",
                    glow = hslHex(h, sat, 0.50f, 0.35f),
                    shadow = "#18000000"
                ),
                ModePalette(
                    bg = "#000000",
                    surface = "#0A0B0E",
                    key = "#0E1015",
                    keyText = "#FFFFFF",
                    func = "#08090C",
                    funcText = "#D6DAE4",
                    accent = hslHex(h, sat.coerceIn(0.76f, 0.98f), 0.58f),
                    accentText = "#000000",
                    border = hslHex(h, 0.22f, 0.24f),
                    glow = hslHex(h, sat, 0.58f, 0.48f),
                    shadow = "#00000000"
                )
            )
        }

        fun ref(token: String, literal: String): String = if (useVariables) "\$$token" else literal

        fun buildLayerSet(p: ModePalette, isDark: Boolean): JSONObject {
            val out = JSONObject()
            if (useVariables) out.put("vars", p.varsJson())
            out.put("colors", p.colorsJson())

            val kb = JSONObject()
                .put("background", ref("bg", p.bg))
                .put("trail", ref("accent", p.accent))
            if (!isDark) {
                kb.put("corner", if (harmony == PaletteHarmony.PASTEL) 26 else if (harmony == PaletteHarmony.MONOCHROME) 20 else 24)
                kb.put("accentPolicy", "locked")
            }

            if (harmony == PaletteHarmony.GLASS_AIR) {
                kb.put("windowBlur", 36)
                kb.put("blurTint", if (isDark) hslHex(h, 0.24f, 0.08f, 0.48f) else hslHex(h, 0.24f, 0.92f, 0.45f))
                kb.put("edge", if (isDark) "#44FFFFFF" else "#AAFFFFFF")
                kb.put(
                    "orbs",
                    JSONArray()
                        .put(orbToJson(hslHex(h, sat, if (isDark) 0.54f else 0.66f, if (isDark) 0.42f else 0.34f), 0.18f, 0.28f, 0.56f))
                        .put(orbToJson(hslHex(analog, sat, if (isDark) 0.52f else 0.68f, if (isDark) 0.36f else 0.30f), 0.82f, 0.74f, 0.54f))
                        .put(orbToJson(hslHex(triadic, (sat * 0.85f), if (isDark) 0.50f else 0.70f, if (isDark) 0.26f else 0.22f), 0.52f, 0.12f, 0.42f))
                )
            } else if (harmony == PaletteHarmony.NEON_CYBER) {
                kb.put(
                    "orbs",
                    JSONArray()
                        .put(orbToJson(hslHex(h, 0.98f, 0.54f, if (isDark) 0.32f else 0.16f), 0.16f, 0.22f, 0.52f))
                        .put(orbToJson(hslHex(analog, 0.96f, 0.52f, if (isDark) 0.26f else 0.14f), 0.84f, 0.80f, 0.50f))
                )
            } else {
                // Очищаем орбы для чистых тем, чтобы не оставались артефакты предыдущей палитры
                kb.put("orbs", JSONArray())
            }
            out.put("keyboard", kb)

            val keyStar = JSONObject()
                .put("background", ref("key", p.key))
                .put("text", ref("keyText", p.keyText))
                .put("shadowColor", p.shadow)
            when (harmony) {
                PaletteHarmony.MATERIAL_YOU -> {
                    keyStar.put("material", "solid").put("radius", 14).put("shadow", 2).put("shadowY", 1)
                }
                PaletteHarmony.NEON_CYBER -> {
                    keyStar.put("material", "solid")
                        .put("radius", 10)
                        .put("border", ref("border", p.border))
                        .put("borderWidth", 1.2)
                        .put("glow", ref("glow", p.glow))
                        .put("shadow", 0)
                }
                PaletteHarmony.GLASS_AIR -> {
                    keyStar.put("material", "glass")
                        .put("radius", 16)
                        .put("border", ref("border", p.border))
                        .put("borderWidth", 0.8)
                        .put(
                            "glass",
                            JSONObject()
                                .put("blur", 14)
                                .put("refraction", 0.55)
                                .put("dispersion", 0.15)
                                .put("highlight", 0.75)
                                .put("rim", 0.7)
                                .put("frost", 0.22)
                                .put("opacity", 0.92)
                        )
                }
                PaletteHarmony.PASTEL -> {
                    keyStar.put("material", "solid")
                        .put("radius", 18)
                        .put("border", ref("border", p.border))
                        .put("borderWidth", 0.8)
                        .put("shadow", 2)
                        .put("shadowY", 1)
                }
                PaletteHarmony.MONOCHROME -> {
                    keyStar.put("material", "solid")
                        .put("radius", 10)
                        .put("border", ref("border", p.border))
                        .put("borderWidth", 1.0)
                        .put("shadow", 1)
                        .put("shadowY", 1)
                }
                PaletteHarmony.AMOLED -> {
                    keyStar.put("material", "solid")
                        .put("radius", 12)
                        .put("border", ref("border", p.border))
                        .put("borderWidth", 1.0)
                        .put("shadow", 0)
                }
            }

            val keyFunc = JSONObject()
                .put("background", ref("func", p.func))
                .put("text", ref("funcText", p.funcText))
            val keyShift = JSONObject()
                .put("background", ref("func", p.func))
                .put("text", ref("accent", p.accent))
            val keySpace = JSONObject()
                .put("background", ref("key", p.key))
                .put("text", ref("funcText", p.funcText))
            val keyEnter = JSONObject()
                .put("background", ref("accent", p.accent))
                .put("text", ref("accentText", p.accentText))
            if (harmony == PaletteHarmony.NEON_CYBER) {
                keyEnter.put("glow", ref("glow", p.glow))
                keyEnter.put("border", ref("accent", p.accent))
                keyFunc.put("border", ref("border", p.border))
            }

            val keys = JSONObject()
                .put("*", keyStar)
                .put("func", keyFunc)
                .put("shift", keyShift)
                .put("space", keySpace)
                .put("enter", keyEnter)
            out.put("keys", keys)

            val popup = JSONObject()
                .put("material", if (harmony == PaletteHarmony.GLASS_AIR) "glass" else "solid")
                .put("background", ref("surface", p.surface))
                .put("text", ref("keyText", p.keyText))
                .put("border", ref("border", p.border))
                .put("borderWidth", 1.0)
                .put("radius", 16)
                .put("shadow", 8)
                .put("shadowColor", p.shadow)
            out.put("popup", popup)

            val chips = JSONObject()
                .put("material", if (harmony == PaletteHarmony.GLASS_AIR) "glass" else "solid")
                .put("background", ref("surface", p.surface))
                .put("text", ref("keyText", p.keyText))
                .put("pressedText", ref("accent", p.accent))
                .put("radius", 16)
            out.put("chips", chips)

            val buttons = JSONObject()
                .put("material", if (harmony == PaletteHarmony.GLASS_AIR) "glass" else "solid")
                .put("background", ref("func", p.func))
                .put("text", ref("accent", p.accent))
                .put("radius", 20)
            out.put("buttons", buttons)

            val panel = JSONObject()
                .put("material", if (harmony == PaletteHarmony.GLASS_AIR) "glass" else "solid")
                .put("background", ref("surface", p.surface))
                .put("text", ref("keyText", p.keyText))
                .put("border", ref("border", p.border))
                .put("borderWidth", 0.8)
                .put("radius", 20)
            out.put("panel", panel)

            return out
        }

        val preservedKeyboardFields = listOf(
            "image", "customFont", "font", "iconStyle", "soundStyle",
            "hapticMode", "animPopup", "animPanel", "trailWidth", "grain", "corner"
        )

        update { o ->
            val skin = o.optJSONObject("skin") ?: JSONObject().also { o.put("skin", it) }
            val preservedOptions = skin.optJSONArray("options")
            val oldLightKb = skin.optJSONObject("keyboard")?.let { JSONObject(it.toString()) }
            val oldDarkKb = skin.optJSONObject("dark")?.optJSONObject("keyboard")?.let { JSONObject(it.toString()) }
            val lightObj = buildLayerSet(light, isDark = false)
            val darkObj = buildLayerSet(dark, isDark = true)

            fun restorePreserved(dstKb: JSONObject?, srcKb: JSONObject?) {
                if (dstKb == null || srcKb == null) return
                for (field in preservedKeyboardFields) {
                    if (srcKb.has(field) && !srcKb.isNull(field)) {
                        dstKb.put(field, deepCloneJsonValue(srcKb.get(field)))
                    }
                }
            }
            restorePreserved(lightObj.optJSONObject("keyboard"), oldLightKb)
            restorePreserved(darkObj.optJSONObject("keyboard"), oldDarkKb)

            // Заменяем визуальные ветки skin, сохраняя пользовательские options и нецветовые поля keyboard
            val toReplace = listOf("vars", "colors", "keyboard", "keys", "popup", "chips", "buttons", "panel", "dark")
            for (k in toReplace) skin.remove(k)
            lightObj.keys().forEach { k -> skin.put(k, lightObj.get(k)) }
            skin.put("dark", darkObj)
            if (preservedOptions != null) skin.put("options", preservedOptions)
        }
    }

    private class ColorBucket {
        var count = 0
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
    }

    private data class ColorCandidate(
        val argb: Int,
        val count: Int,
        val sat: Float,
        val lum: Float,
        val score: Float
    )

    /** Быстрое извлечение доминирующих и акцентных цветов из изображения (квантование 4-bit RGB + скоринг). */
    fun extractColorsFromBitmap(bitmap: Bitmap, maxColors: Int = 6): List<Int> {
        if (maxColors <= 0 || bitmap.width <= 0 || bitmap.height <= 0) return emptyList()
        var swCopy: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)?.also { swCopy = it } ?: return emptyList()
            } else {
                bitmap
            }
            val targetMax = 48
            val scale = min(1f, targetMax.toFloat() / max(readable.width, readable.height))
            val w = max(1, (readable.width * scale).roundToInt())
            val h = max(1, (readable.height * scale).roundToInt())
            val work = if (w != readable.width || h != readable.height) {
                Bitmap.createScaledBitmap(readable, w, h, true).also { scaled = it }
            } else {
                readable
            }
            val px = IntArray(w * h)
            work.getPixels(px, 0, w, 0, 0, w, h)

            // Квантование в 4-битные корзины на канал (16×16×16 = 4096) с накоплением точного среднего
            val buckets = HashMap<Int, ColorBucket>(256)
            var totalOpaque = 0
            for (c in px) {
                val a = (c ushr 24) and 0xFF
                if (a < 128) continue
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                val bucket = buckets.getOrPut(key) { ColorBucket() }
                bucket.count++
                bucket.sumR += r
                bucket.sumG += g
                bucket.sumB += b
                totalOpaque++
            }
            if (totalOpaque == 0) return emptyList()

            val hsl = FloatArray(3)
            val candidates = buckets.values.map { b ->
                val r = (b.sumR / b.count).toInt().coerceIn(0, 255)
                val g = (b.sumG / b.count).toInt().coerceIn(0, 255)
                val bl = (b.sumB / b.count).toInt().coerceIn(0, 255)
                val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
                ColorUtils.colorToHSL(argb, hsl)
                val pop = b.count.toFloat() / totalOpaque
                val vibrancy = hsl[1] * (1f - abs(hsl[2] - 0.52f) * 1.4f).coerceIn(0.15f, 1f)
                val score = pop * 2.4f + vibrancy * 1.35f + sqrt(pop) * 0.6f
                ColorCandidate(argb, b.count, hsl[1], hsl[2], score)
            }

            val selected = ArrayList<Int>(maxColors)
            fun isDistinct(argb: Int, minDist: Float): Boolean {
                val r1 = (argb shr 16) and 0xFF
                val g1 = (argb shr 8) and 0xFF
                val b1 = argb and 0xFF
                return selected.none { other ->
                    val dr = r1 - ((other shr 16) and 0xFF)
                    val dg = g1 - ((other shr 8) and 0xFF)
                    val db = b1 - (other and 0xFF)
                    sqrt((dr * dr + dg * dg + db * db).toFloat()) < minDist
                }
            }

            // 1) Самый насыщенный выразительный акцент (идеален как seed)
            candidates
                .filter { it.sat >= 0.25f && it.lum in 0.18f..0.84f }
                .maxByOrNull { it.sat * 1.6f + sqrt(it.count.toFloat() / totalOpaque) }
                ?.let { selected += it.argb }

            // 2) Главный доминирующий цвет фона
            candidates
                .maxByOrNull { it.count }
                ?.let { if (selected.size < maxColors && isDistinct(it.argb, 38f)) selected += it.argb }

            // 3) Остальные по общему рейтингу с дистанцией между оттенками
            val sorted = candidates.sortedByDescending { it.score }
            for (threshold in floatArrayOf(52f, 34f, 18f)) {
                if (selected.size >= maxColors) break
                for (c in sorted) {
                    if (selected.size >= maxColors) break
                    if (isDistinct(c.argb, threshold)) selected += c.argb
                }
            }
            selected
        } finally {
            scaled?.takeIf { it !== bitmap && it !== swCopy }?.recycle()
            swCopy?.recycle()
        }
    }

    private fun hslHex(h: Float, s: Float, l: Float, alpha: Float = 1f): String {
        val rgb = ColorUtils.HSLToColor(
            floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
        ) and 0x00FFFFFF
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return studioColorHex((a shl 24) or rgb)
    }

    // =========================================================================
    // 7. CUSTOM THEME OPTIONS (skin.options) BUILDER CRUD
    // =========================================================================

    fun declaredOptions(): List<EditableOption> {
        val arr = root().optJSONObject("skin")?.optJSONArray("options") ?: return emptyList()
        return (0 until min(arr.length(), MAX_OPTIONS)).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").trim()
            if (id.isEmpty()) return@mapNotNull null
            val type = o.optString("type", "slider").lowercase(Locale.US)
            val defaultVal: Any = when (type) {
                "toggle" -> o.optBoolean("default", false)
                "choice" -> o.optString("default", "")
                else -> o.optDouble("default", 1.0).toFloat()
            }
            EditableOption(
                id = id,
                title = o.optString("title", id),
                type = type,
                defaultVal = defaultVal,
                min = o.optDouble("min", 0.0).toFloat(),
                max = o.optDouble("max", 1.0).toFloat(),
                knob = o.optString("knob", ""),
                format = o.optString("format", "percent"),
                onPatchJson = o.optJSONObject("on")?.toString(2).orEmpty(),
                offPatchJson = o.optJSONObject("off")?.toString(2).orEmpty()
            )
        }
    }

    fun addOrUpdateOption(opt: EditableOption, previousId: String? = null) {
        val cleanId = opt.id.trim()
        if (cleanId.isEmpty()) return
        val matchId = previousId?.trim()?.takeIf { it.isNotEmpty() } ?: cleanId
        val cleanType = opt.type.trim().lowercase(Locale.US).ifEmpty { "slider" }
        update { o ->
            val skin = o.optJSONObject("skin") ?: JSONObject().also { o.put("skin", it) }
            val arr = skin.optJSONArray("options") ?: JSONArray().also { skin.put("options", it) }
            var existingIndex = -1
            var existingObj: JSONObject? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optString("id") == matchId) {
                    existingIndex = i
                    existingObj = item
                    break
                }
            }
            if (existingIndex < 0 && matchId != cleanId) {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    if (item.optString("id") == cleanId) {
                        existingIndex = i
                        existingObj = item
                        break
                    }
                }
            }
            val encoded = JSONObject()
                .put("id", cleanId)
                .put("title", opt.title.trim().ifEmpty { cleanId })
                .put("type", cleanType)
            when (cleanType) {
                "toggle" -> {
                    val defBool = opt.defaultVal == true || opt.defaultVal.toString().equals("true", ignoreCase = true)
                    encoded.put("default", defBool)
                    if (opt.onPatchJson.isNotBlank()) {
                        runCatching { JSONObject(opt.onPatchJson) }.getOrNull()?.let { encoded.put("on", it) }
                    }
                    if (opt.offPatchJson.isNotBlank()) {
                        runCatching { JSONObject(opt.offPatchJson) }.getOrNull()?.let { encoded.put("off", it) }
                    }
                }
                "choice" -> {
                    encoded.put("default", opt.defaultVal.toString())
                    val prevChoices = existingObj?.optJSONArray("choices")
                    encoded.put("choices", if (prevChoices != null) JSONArray(prevChoices.toString()) else JSONArray())
                }
                else -> {
                    val defNum = (opt.defaultVal as? Number)?.toDouble()
                        ?: opt.defaultVal.toString().toDoubleOrNull()
                        ?: 1.0
                    encoded.put("default", defNum)
                    encoded.put("min", opt.min.toDouble())
                    encoded.put("max", opt.max.toDouble())
                    if (opt.knob.isNotBlank()) encoded.put("knob", opt.knob.trim())
                    if (opt.format.isNotBlank()) encoded.put("format", opt.format.trim())
                }
            }
            if (existingIndex >= 0) {
                arr.put(existingIndex, encoded)
                if (matchId != cleanId) {
                    val dedup = JSONArray()
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        if (i != existingIndex && item.optString("id") == cleanId) continue
                        dedup.put(item)
                    }
                    skin.put("options", dedup)
                }
            } else if (arr.length() < MAX_OPTIONS) {
                arr.put(encoded)
            }
        }
    }

    fun removeOption(id: String) {
        update { o ->
            val skin = o.optJSONObject("skin") ?: return@update
            val arr = skin.optJSONArray("options") ?: return@update
            val next = JSONArray()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optString("id") != id) next.put(item)
            }
            if (next.length() == 0) skin.remove("options") else skin.put("options", next)
        }
    }

    // =========================================================================
    // 8. THEME-BUNDLED ASSETS (files JSON object)
    // =========================================================================

    fun filesMap(): Map<String, String> {
        val files = root().optJSONObject("files") ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        files.keys().forEach { k ->
            val v = files.optString(k)
            if (v.isNotEmpty()) out[k] = v
        }
        return out
    }

    fun putAsset(name: String, base64: String) {
        val clean = name.trim().replace('\\', '/').trimStart('/')
        if (clean.isBlank() || clean.split('/').any { it == ".." || it == "." }) return
        update { o ->
            val files = o.optJSONObject("files") ?: JSONObject().also { o.put("files", it) }
            files.put(clean, base64)
        }
    }

    fun removeAsset(name: String) {
        update { o ->
            val files = o.optJSONObject("files") ?: return@update
            files.remove(name)
            if (files.length() == 0) o.remove("files")
        }
    }

    fun hasAssets(): Boolean = (root().optJSONObject("files")?.length() ?: 0) > 0

    private fun sanitizeAssetName(name: String): String? {
        val clean = name.trim().replace('\\', '/').trimStart('/')
        return if (clean.isBlank() || clean.split('/').any { it == ".." || it == "." }) null else clean
    }

    private fun isAssetReferenced(o: JSONObject, assetName: String): Boolean {
        if (assetName.isEmpty()) return false
        for (dark in listOf(false, true)) {
            val kb = target(o, listOf("keyboard"), false, dark) ?: continue
            if (kb.optJSONObject("image")?.optString("asset") == assetName) return true
            if (kb.optString("customFont") == assetName) return true
        }
        return false
    }

    /** Атомарно (1 шаг Undo) прикрепляет фоновое изображение к теме и записывает его настройки в keyboard.image. */
    fun setBundledImage(assetName: String, base64: String, imageObj: JSONObject) {
        val clean = sanitizeAssetName(assetName) ?: return
        update { o ->
            val kb = target(o, listOf("keyboard"), true, editDark) ?: return@update
            val prevAsset = kb.optJSONObject("image")?.optString("asset").orEmpty()
            val files = o.optJSONObject("files") ?: JSONObject().also { o.put("files", it) }
            files.put(clean, base64)
            val imgCopy = JSONObject(imageObj.toString()).put("asset", clean)
            kb.put("image", imgCopy)
            if (prevAsset.isNotEmpty() && prevAsset != clean && !isAssetReferenced(o, prevAsset)) {
                files.remove(prevAsset)
            }
        }
    }

    /** Атомарно (1 шаг Undo) удаляет фоновое фото и неиспользуемый ассет; в тёмной теме при наследуемом фото ставит пустой asset. */
    fun removeBundledImage(clearInDarkIfInherited: Boolean = true) {
        update { o ->
            val kb = target(o, listOf("keyboard"), create = false, dark = editDark)
            val prevAsset = kb?.optJSONObject("image")?.optString("asset").orEmpty()
            val lightHasImage = editDark &&
                target(o, listOf("keyboard"), false, dark = false)
                    ?.optJSONObject("image")?.optString("asset")?.isNotEmpty() == true

            if (editDark && clearInDarkIfInherited && lightHasImage) {
                target(o, listOf("keyboard"), create = true, dark = true)
                    ?.put("image", JSONObject().put("asset", ""))
            } else {
                kb?.remove("image")
            }

            if (prevAsset.isNotEmpty() && !isAssetReferenced(o, prevAsset)) {
                val files = o.optJSONObject("files")
                if (files != null) {
                    files.remove(prevAsset)
                    if (files.length() == 0) o.remove("files")
                }
            }
        }
    }

    /** Атомарно (1 шаг Undo) прикрепляет TTF/OTF-шрифт, прописывая files, keyboard.customFont и keyboard.font = "custom". */
    fun setBundledFont(assetName: String, base64: String) {
        val clean = sanitizeAssetName(assetName) ?: return
        update { o ->
            val kb = target(o, listOf("keyboard"), true, editDark) ?: return@update
            val prevFont = kb.optString("customFont")
            val files = o.optJSONObject("files") ?: JSONObject().also { o.put("files", it) }
            files.put(clean, base64)
            kb.put("customFont", clean)
            kb.put("font", "custom")
            if (prevFont.isNotEmpty() && prevFont != clean && !isAssetReferenced(o, prevFont)) {
                files.remove(prevFont)
            }
        }
    }

    /** Атомарно (1 шаг Undo) убирает встроенный шрифт, сбрасывает font = "custom" и чистит неиспользуемый файл из files. */
    fun removeBundledFont() {
        update { o ->
            val kb = target(o, listOf("keyboard"), false, editDark) ?: return@update
            val prevFont = kb.optString("customFont")
            kb.remove("customFont")
            if (kb.optString("font").equals("custom", ignoreCase = true)) {
                kb.remove("font")
            }
            if (prevFont.isNotEmpty() && !isAssetReferenced(o, prevFont)) {
                val files = o.optJSONObject("files")
                if (files != null) {
                    files.remove(prevFont)
                    if (files.length() == 0) o.remove("files")
                }
            }
        }
    }

    /** Атомарно (1 шаг Undo) прикрепляет аудиофайл к выбранной группе/клавише темы. */
    fun setBundledKeySound(path: List<String>, assetName: String, base64: String) {
        val clean = sanitizeAssetName(assetName) ?: return
        update { o ->
            val node = target(o, path, true, editDark) ?: return@update
            val prev = node.optString("sound")
            val prevAsset = if (prev.startsWith("asset:")) prev.removePrefix("asset:") else ""
            val files = o.optJSONObject("files") ?: JSONObject().also { o.put("files", it) }
            files.put(clean, base64)
            node.put("sound", "asset:$clean")
            if (prevAsset.isNotEmpty() && prevAsset != clean && !isAssetReferenced(o, prevAsset)) {
                files.remove(prevAsset)
            }
        }
    }

    /** Атомарно убирает звук с группы/клавиши и чистит неиспользуемый аудиофайл из files. */
    fun clearBundledKeySound(path: List<String>) {
        update { o ->
            val node = target(o, path, false, editDark) ?: return@update
            val prev = node.optString("sound")
            val prevAsset = if (prev.startsWith("asset:")) prev.removePrefix("asset:") else ""
            node.remove("sound")
            if (prevAsset.isNotEmpty() && !isAssetReferenced(o, prevAsset)) {
                val files = o.optJSONObject("files")
                if (files != null) {
                    files.remove(prevAsset)
                    if (files.length() == 0) o.remove("files")
                }
            }
        }
    }

    /** Список селекторов клавиш, у которых задан индивидуальный звук в текущей теме. */
    fun keySoundEntries(dark: Boolean = editDark): List<Pair<String, String>> {
        val o = root()
        val out = LinkedHashMap<String, String>()
        target(o, listOf("keys"), false, dark = false)?.let { keys ->
            keys.keys().forEach { sel ->
                val snd = keys.optJSONObject(sel)?.optString("sound").orEmpty()
                if (snd.isNotEmpty()) out[sel] = snd
            }
        }
        if (dark) {
            target(o, listOf("keys"), false, dark = true)?.let { keys ->
                keys.keys().forEach { sel ->
                    val snd = keys.optJSONObject(sel)?.optString("sound").orEmpty()
                    if (snd.isNotEmpty()) out[sel] = snd
                }
            }
        }
        return out.entries.map { it.key to it.value }
    }

    /**
     * Обновляет цвет в "colors" и синхронизирует его с ключевыми слоями темы (Enter, Shift, кнопки, след свайпа,
     * фон, буквы, служебные), чтобы правка любого цвета палитры — особенно акцента — сразу была видна на клавиатуре.
     */
    fun setPaletteColor(colorKey: String, value: String?) {
        update { o ->
            val colors = target(o, listOf("colors"), true, editDark) ?: return@update
            val prevRaw = colors.optString(colorKey).takeIf { it.isNotEmpty() }
            if (value == null) colors.remove(colorKey) else colors.put(colorKey, value)

            val vars = target(o, listOf("vars"), false, editDark)
            val varName = if (colorKey == "background") "bg" else colorKey
            if (value != null && vars != null && vars.has(varName) && !value.startsWith("$")) {
                vars.put(varName, value)
            }

            fun applySurfaceColor(stylePath: List<String>, newColor: String?) {
                val st = target(o, stylePath, newColor != null, editDark) ?: return
                if (newColor == null) {
                    st.remove("background")
                    st.optJSONObject("glass")?.let { g ->
                        g.remove("tint")
                        if (g.length() == 0) st.remove("glass")
                    }
                    return
                }
                val effMat = (st.optString("material").ifEmpty {
                    target(o, listOf("keys", "*"), false, editDark)?.optString("material").orEmpty()
                }).ifEmpty {
                    target(o, listOf("keys", "*"), false, dark = false)?.optString("material").orEmpty()
                }.lowercase(Locale.US)
                if (effMat == "glass") {
                    val g = st.optJSONObject("glass") ?: JSONObject().also { st.put("glass", it) }
                    g.put("tint", newColor)
                    st.remove("background")
                } else {
                    st.put("background", newColor)
                }
            }

            fun matchesPrevAccent(raw: String): Boolean {
                if (raw.isEmpty()) return false
                if (raw.equals("\$accent", true)) return true
                return prevRaw != null && raw.equals(prevRaw, true)
            }

            when (colorKey) {
                "background" -> {
                    val kb = target(o, listOf("keyboard"), value != null, editDark)
                    if (value == null) kb?.remove("background")
                    else if (kb != null && (kb.opt("background") == null || kb.opt("background") is String)) {
                        kb.put("background", value)
                    }
                }
                "key" -> applySurfaceColor(listOf("keys", "*"), value)
                "keyText" -> {
                    val star = target(o, listOf("keys", "*"), value != null, editDark)
                    if (value == null) star?.remove("text") else star?.put("text", value)
                }
                "func" -> applySurfaceColor(listOf("keys", "func"), value)
                "funcText" -> {
                    val fn = target(o, listOf("keys", "func"), value != null, editDark)
                    if (value == null) fn?.remove("text") else fn?.put("text", value)
                }
                "accent" -> {
                    applySurfaceColor(listOf("keys", "enter"), value)
                    // Если в теме заданы подселекторы enter:send / enter:search / enter:done и т.д. — тоже обновляем их акцент
                    val keysNode = target(o, listOf("keys"), false, editDark)
                    if (keysNode != null) {
                        val enterVariants = keysNode.keys().asSequence().filter { it.startsWith("enter:") }.toList()
                        for (sel in enterVariants) {
                            applySurfaceColor(listOf("keys", sel), value)
                        }
                        keysNode.optJSONObject("enter")?.let { ent ->
                            if (value == null) {
                                ent.remove("pressedBackground")
                            } else {
                                if (matchesPrevAccent(ent.optString("pressedBackground"))) ent.put("pressedBackground", value)
                                if (matchesPrevAccent(ent.optString("border"))) ent.put("border", value)
                            }
                        }
                    }
                    val shift = target(o, listOf("keys", "shift"), value != null, editDark)
                    if (value == null) {
                        shift?.remove("activeBackground")
                    } else if (shift != null) {
                        shift.put("activeBackground", value)
                        if (shift.has("pressedBackground") && (prevRaw == null || matchesPrevAccent(shift.optString("pressedBackground")))) {
                            shift.put("pressedBackground", value)
                        }
                        if (matchesPrevAccent(shift.optString("text"))) {
                            shift.put("text", value)
                        }
                    }
                    val kb = target(o, listOf("keyboard"), value != null, editDark)
                    if (value == null) kb?.remove("trail") else kb?.put("trail", value)
                    val popup = target(o, listOf("popup"), false, editDark)
                    if (popup != null && value != null) {
                        popup.put("pressedBackground", value)
                    }
                    val buttons = target(o, listOf("buttons"), false, editDark)
                    if (buttons != null && value != null) {
                        val curBtnBg = buttons.optString("background")
                        val curBtnText = buttons.optString("text")
                        if (matchesPrevAccent(curBtnText)) {
                            buttons.put("text", value)
                        } else if (curBtnBg.isEmpty() || matchesPrevAccent(curBtnBg)) {
                            if (buttons.optString("material").equals("glass", true)) {
                                val g = buttons.optJSONObject("glass") ?: JSONObject().also { buttons.put("glass", it) }
                                g.put("tint", value)
                            } else {
                                buttons.put("background", value)
                            }
                        }
                    }
                    val chips = target(o, listOf("chips"), false, editDark)
                    if (chips != null && value != null) {
                        if (chips.has("pressedBackground") && (prevRaw == null || matchesPrevAccent(chips.optString("pressedBackground")))) {
                            chips.put("pressedBackground", value)
                        }
                        if (matchesPrevAccent(chips.optString("pressedText"))) {
                            chips.put("pressedText", value)
                        }
                    }
                }
                "accentText" -> {
                    val enter = target(o, listOf("keys", "enter"), value != null, editDark)
                    if (value == null) {
                        enter?.remove("text")
                        enter?.remove("pressedText")
                    } else if (enter != null) {
                        enter.put("text", value)
                        enter.put("pressedText", value)
                    }
                    val shift = target(o, listOf("keys", "shift"), false, editDark)
                    if (shift != null) {
                        if (value == null) shift.remove("activeText") else shift.put("activeText", value)
                    }
                    val popup = target(o, listOf("popup"), false, editDark)
                    if (popup != null && value != null) {
                        popup.put("pressedText", value)
                    }
                }
            }
        }
    }

    // =========================================================================
    // 9. PREVIEW, VALIDATION, SAVE & SHARE (.json & .zip)
    // =========================================================================

    fun skin(): KeyboardSkin? = runCatching { SkinParser.parse(root().getJSONObject("skin")) }.getOrNull()

    fun error(): String? = runCatching {
        val o = JSONObject(json)
        val skinObj = o.optJSONObject("skin") ?: throw IllegalArgumentException("нет блока skin")
        SkinParser.parse(skinObj)
        null
    }.getOrElse { it.message ?: tr("ошибка") }

    @Suppress("UNUSED_PARAMETER")
    fun preview(settings: KeyboardSettings): KeyboardSkin? = runCatching {
        root().optJSONObject("skin")?.let { SkinParser.parse(it).forMode(editDark) }
    }.getOrNull()

    fun pluginId(): String = root().optString("id")

    fun exportJsonText(): String = root().toString(2)

    /** JSON темы без блока "files" (чтобы вкладка «Код» не тормозила на мегабайтных base64 фото и шрифтах). */
    fun exportEditableJsonWithoutFiles(): String {
        val o = root()
        o.remove("files")
        return o.toString(2)
    }

    /** Применяет отредактированный JSON из вкладки «Код», сохраняя существующие "files" и валидируя схему. */
    fun applyEditableJsonPreservingFiles(raw: String): Result<Unit> = runCatching {
        val parsed = JSONObject(raw)
        if (!parsed.has("files")) {
            val existingFiles = root().optJSONObject("files")
            if (existingFiles != null && existingFiles.length() > 0) {
                parsed.put("files", JSONObject(existingFiles.toString()))
            }
        }
        val mergedJson = parsed.toString()
        val skinObj = parsed.optJSONObject("skin")
            ?: throw IllegalArgumentException(tr("Отсутствует секция skin"))
        SkinParser.parse(skinObj)
        PluginParser.parse(mergedJson, false)
        replaceRawJson(mergedJson)
    }

    fun save(context: Context): Result<KeyboardPlugin> {
        val o = root()
        val originalId = o.optString("id")
        if (!originalId.startsWith("user.")) o.put("id", "user.theme.${System.currentTimeMillis()}")
        if (o.optString("name").isBlank()) o.put("name", tr("Моя тема"))

        // Если тема редактируется из архива с @archive:-ссылками, инлайним небольшие ассеты, чтобы importText прошёл чисто
        val filesObj = o.optJSONObject("files")
        if (filesObj != null) {
            val keys = filesObj.keys().asSequence().toList()
            for (k in keys) {
                val v = filesObj.optString(k)
                if (v.startsWith(PluginArchive.PREFIX)) {
                    val bytes = PluginArchive.bytes(context, originalId, v, PluginArchive.MAX_INLINE)
                    if (bytes != null) {
                        filesObj.put(k, Base64.encodeToString(bytes, Base64.NO_WRAP))
                    } else {
                        filesObj.remove(k)
                    }
                }
            }
            if (filesObj.length() == 0) o.remove("files")
        }

        val wasDirty = dirty
        return PluginRepository.importText(context, o.toString(2)).onSuccess { plugin ->
            if (wasDirty) {
                draftOptions = emptyMap()
                val sp = KeyboardPrefs.current(context)
                val options = runCatching { JSONObject(sp.skinOptions.ifBlank { "{}" }) }.getOrDefault(JSONObject())
                if (options.has(plugin.id)) {
                    options.remove(plugin.id)
                    KeyboardPrefs.edit(context) { putString(ThemeOptions.PREF, options.toString()) }
                }
            } else if (draftOptions.isNotEmpty()) {
                val sp = KeyboardPrefs.current(context)
                val options = runCatching { JSONObject(sp.skinOptions.ifBlank { "{}" }) }.getOrDefault(JSONObject())
                options.put(plugin.id, JSONObject(draftOptions))
                KeyboardPrefs.edit(context) { putString(ThemeOptions.PREF, options.toString()) }
            }
            ThemeEditor.apply(context, plugin.id)
            json = o.toString()
            dirty = false
        }
    }

    /** Упаковывает текущую тему с ассетами в .zip: plugin.json (без блока files) + бинарные файлы ассетов. */
    fun writeZip(context: Context, output: OutputStream) {
        val manifest = JSONObject(root().toString())
        val originalId = manifest.optString("id")
        val filesObj = manifest.optJSONObject("files")
        manifest.remove("files")
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("plugin.json"))
            zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            if (filesObj != null) {
                val keys = filesObj.keys().asSequence().toList()
                for (rawName in keys) {
                    val entryName = rawName.replace('\\', '/').trimStart('/')
                    if (entryName.isBlank() || entryName == "plugin.json" || entryName.split('/').any { it == ".." || it == "." }) continue
                    val value = filesObj.optString(rawName)
                    if (value.isEmpty()) continue
                    if (value.startsWith(PluginArchive.PREFIX)) {
                        val archived = PluginArchive.file(context, originalId, value)
                        if (archived != null) {
                            zip.putNextEntry(ZipEntry(entryName))
                            archived.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                    } else {
                        val payload = value.substringAfter("base64,", value)
                        val bytes = runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull() ?: continue
                        zip.putNextEntry(ZipEntry(entryName))
                        zip.write(bytes)
                        zip.closeEntry()
                    }
                }
            }
        }
    }

    fun shareTheme(context: Context) {
        val o = root()
        val title = o.optString("name").ifBlank { tr("Моя тема") }
        if (!hasAssets()) {
            ThemeEditor.shareText(context, o.toString(2), title)
            return
        }
        val shared = runCatching {
            val dir = File(context.cacheDir, "shared_themes").apply { mkdirs() }
            dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }?.forEach { it.delete() }
            val safe = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim('.', ' ').take(64).ifBlank { "theme" }
            val file = File(dir, "$safe.zip")
            FileOutputStream(file).use { writeZip(context, it) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(
                    Intent.EXTRA_TEXT,
                    tr("Архив темы «{0}» для Expressive Keyboard. Импортируйте его в «Темы» → «Импорт темы».", title)
                )
                clipData = ClipData.newRawUri(title, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, tr("Поделиться темой")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (shared.isFailure) {
            Toast.makeText(context, tr("Не удалось поделиться темой"), Toast.LENGTH_SHORT).show()
        }
    }
}
