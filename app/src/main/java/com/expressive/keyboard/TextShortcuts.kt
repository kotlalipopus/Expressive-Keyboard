package com.expressive.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// ============================================================================
// Text shortcuts: the user types "omw" and the middle suggestion offers "On my way!".
// Kept in the keyboard preferences as JSON, so settings backup and restore carry them.
// The expansion may use plugin template variables: {date}, {time}, {clipboard}, {newline}…
// ============================================================================

object TextShortcuts {
    const val KEY = "text_shortcuts"
    const val MAX = 500
    const val MAX_TRIGGER = 32

    data class Shortcut(val trigger: String, val text: String)

    // parsed once per change of the stored string: the lookup runs on every keypress
    @Volatile private var cachedRaw: String? = null
    @Volatile private var cachedList: List<Shortcut> = emptyList()
    @Volatile private var cachedMap: Map<String, String> = emptyMap()

    fun parse(raw: String?): List<Shortcut> = runCatching {
        if (raw.isNullOrBlank()) return emptyList()
        val a = JSONArray(raw)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val t = normalizeTrigger(o.optString("k"))
            val v = o.optString("v")
            if (t.isEmpty() || v.isEmpty()) null else Shortcut(t, v)
        }
    }.getOrDefault(emptyList())

    fun encode(list: List<Shortcut>): String {
        val a = JSONArray()
        for (s in list) a.put(JSONObject().put("k", s.trigger).put("v", s.text))
        return a.toString()
    }

    /** A trigger is one word without spaces, compared in lower case. */
    fun normalizeTrigger(raw: String): String = raw.trim().lowercase().take(MAX_TRIGGER)

    fun isValidTrigger(t: String): Boolean = t.isNotEmpty() && t.none { it.isWhitespace() }

    private fun refresh(raw: String?) {
        if (raw == cachedRaw) return
        val list = parse(raw)
        cachedList = list
        cachedMap = list.associate { it.trigger to it.text }
        cachedRaw = raw
    }

    fun list(context: Context): List<Shortcut> {
        refresh(KeyboardPrefs.prefs(context).getString(KEY, null))
        return cachedList
    }

    /** Expansion for the typed word, or null. */
    fun lookup(context: Context, word: String): String? {
        if (word.isEmpty() || word.length > MAX_TRIGGER) return null
        refresh(KeyboardPrefs.prefs(context).getString(KEY, null))
        val map = cachedMap
        return if (map.isEmpty()) null else map[word.lowercase()]
    }

    /** Adds or replaces the shortcut for [trigger]; false if the trigger is not one word or the list is full. */
    fun put(context: Context, trigger: String, text: String, replacing: String? = null): Boolean {
        val t = normalizeTrigger(trigger)
        if (!isValidTrigger(t) || text.isEmpty()) return false
        val list = list(context).filter { it.trigger != t && it.trigger != replacing }.toMutableList()
        if (list.size >= MAX) return false
        list.add(0, Shortcut(t, text))
        save(context, list)
        return true
    }

    fun remove(context: Context, trigger: String) = save(context, list(context).filter { it.trigger != trigger })

    private fun save(context: Context, list: List<Shortcut>) {
        KeyboardPrefs.edit(context) { putString(KEY, encode(list)) }
    }
}
