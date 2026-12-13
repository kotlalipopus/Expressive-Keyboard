package com.expressive.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.javascript.Undefined
import java.io.File

class PluginApiAndQuotesTest {

    private fun smartQuotesSource(): String {
        val file = File("src/main/assets/plugins/smart_quotes.js").takeIf { it.exists() }
            ?: File("app/src/main/assets/plugins/smart_quotes.js")
        assertTrue("smart_quotes.js should exist at ${file.path}", file.exists())
        return file.readText()
    }

    private fun loadSmartQuotes(
        languageProvider: () -> String,
        beforeProvider: () -> String
    ): (String) -> Any? {
        val runtime = RhinoPluginRuntime()
        var handler: PluginScriptFunction? = null
        val kb = linkedMapOf<String, Any?>(
            "on" to ScriptBinding("on") { args ->
                if (args.getOrNull(0)?.toString() == "key") {
                    handler = args.getOrNull(1).scriptFunction()
                }
                Unit
            },
            "language" to ScriptBinding("language") { _ -> languageProvider() },
            "textBefore" to ScriptBinding("textBefore") { _ -> beforeProvider() }
        )
        runtime.execute(2000L) {
            runtime.load(mapOf("kb" to kb), "", smartQuotesSource(), "smart_quotes.js")
        }
        val keyHandler = requireNotNull(handler) { "smart_quotes.js did not register a key handler" }
        return { text ->
            runtime.execute(300L) {
                ScriptHost.fromJs(runtime.call(keyHandler, arrayOf(mapOf("text" to text)), readResult = true))
            }
        }
    }

    @Test
    fun smartQuotesManifestIsDisabledByDefault() {
        val source = smartQuotesSource()
        assertTrue(source.contains("\"id\": \"builtin.smart-quotes\""))
        assertTrue(source.contains("\"enabledByDefault\": false"))
    }

    @Test
    fun smartQuotesDoesNotReplaceDoubleQuoteOnEnglishLayouts() {
        var lang = "en"
        var before = ""
        val onKey = loadSmartQuotes({ lang }, { before })

        for (englishLang in listOf("en", "en-gb", "en-US", "en_AU")) {
            lang = englishLang
            before = ""
            assertNull("Expected passthrough on $englishLang at start", onKey("\""))
            before = "hello"
            assertNull("Expected passthrough on $englishLang after word", onKey("\""))
            before = "«"
            assertNull("Expected passthrough on $englishLang after guillemet", onKey("\""))
        }
    }

    @Test
    fun smartQuotesStillWorksOnGuillemetLanguages() {
        var lang = "ru"
        var before = ""
        val onKey = loadSmartQuotes({ lang }, { before })

        assertEquals("«", onKey("\""))
        before = " "
        assertEquals("«", onKey("\""))
        before = "привет"
        assertEquals("»", onKey("\""))
        before = "«"
        assertEquals("»", onKey("\""))
        before = "5"
        assertEquals("»", onKey("\""))
        assertNull(onKey("a"))

        lang = "fr"
        before = ""
        assertEquals("«", onKey("\""))
        before = "bonjour"
        assertEquals("»", onKey("\""))

        lang = "de-ch"
        before = ""
        assertEquals("«", onKey("\""))

        lang = "de"
        before = ""
        assertNull(onKey("\""))
    }

    private fun builtIn(id: String, enabledByDefault: Boolean) = KeyboardPlugin(
        id = id,
        name = id,
        version = "1.0",
        author = "test",
        description = "",
        icon = "",
        permissions = emptySet(),
        actions = emptyList(),
        shortcuts = emptyMap(),
        symbols = emptyList(),
        theme = null,
        builtIn = true,
        enabledByDefault = enabledByDefault
    )

    @Test
    fun builtInResolutionDisablesSmartQuotesByDefaultAndMigratesLegacyInstalls() {
        val plugins = listOf(
            builtIn("builtin.smart-quotes", enabledByDefault = false),
            builtIn("builtin.calculator", enabledByDefault = true)
        )

        val fresh = PluginRepository.resolveBuiltInState(
            list = plugins,
            currentDisabled = emptySet(),
            currentKnown = emptySet(),
            smartQuotesMigrated = false
        )
        assertTrue("builtin.smart-quotes" in fresh.disabled)
        assertFalse("builtin.calculator" in fresh.disabled)
        assertTrue(fresh.smartQuotesMigrated)
        assertTrue(fresh.changed)

        val legacyUpgrade = PluginRepository.resolveBuiltInState(
            list = plugins,
            currentDisabled = emptySet(),
            currentKnown = setOf("builtin.smart-quotes", "builtin.calculator"),
            smartQuotesMigrated = false
        )
        assertTrue("builtin.smart-quotes" in legacyUpgrade.disabled)
        assertTrue(legacyUpgrade.smartQuotesMigrated)
        assertTrue(legacyUpgrade.changed)

        val manuallyEnabled = PluginRepository.resolveBuiltInState(
            list = plugins,
            currentDisabled = emptySet(),
            currentKnown = setOf("builtin.smart-quotes", "builtin.calculator"),
            smartQuotesMigrated = true
        )
        assertFalse("builtin.smart-quotes" in manuallyEnabled.disabled)
        assertFalse(manuallyEnabled.changed)
    }

    @Test
    fun jsBoolCoercionAndFloatingBridgeDefaults() {
        assertTrue(ScriptHost.jsBool(true, false))
        assertFalse(ScriptHost.jsBool(false, true))
        assertTrue(ScriptHost.jsBool(null, true))
        assertFalse(ScriptHost.jsBool(Undefined.instance, false))
        assertTrue(ScriptHost.jsBool(1.0, false))
        assertFalse(ScriptHost.jsBool(0.0, true))
        assertFalse(ScriptHost.jsBool(Double.NaN, true))
        assertTrue(ScriptHost.jsBool("yes", false))
        assertFalse(ScriptHost.jsBool("", true))

        val bridge = object : ScriptBridge {
            override fun scriptCommit(text: String) {}
            override fun scriptDelete(before: Int, after: Int) {}
            override fun scriptTextBefore(n: Int) = ""
            override fun scriptTextAfter(n: Int) = ""
            override fun scriptSelected() = ""
            override fun scriptSetSelection(start: Int, end: Int) {}
            override fun scriptKey(name: String) {}
            override fun scriptLanguage() = "en"
            override fun scriptSetLanguage(id: String) = false
            override fun scriptShift() = "off"
            override fun scriptSetShift(state: String) {}
            override fun scriptField(): Map<String, Any?> = emptyMap()
            override fun scriptOpenPanel(id: String) {}
            override fun scriptStatus(text: String) {}
            override fun scriptVibrate(ms: Int) {}
            override fun scriptClipboard(): List<String> = emptyList()
            override fun scriptCopy(text: String) {}
            override fun scriptSuggestions(words: List<String>, pick: ((String, Int) -> Unit)?) {}
            override fun scriptHide() {}
        }
        assertNull(bridge.scriptIsFloating())
        assertFalse(bridge.scriptSetFloating(true))
    }
}
