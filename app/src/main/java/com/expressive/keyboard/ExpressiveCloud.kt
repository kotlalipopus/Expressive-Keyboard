package com.expressive.keyboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

// ============================================================================
// EXPRESSIVE CLOUD — ОБЩИЙ CLOUDFLARE WORKER (КЛАВИАТУРА + ЛАУНЧЕР + ВИДЖЕТЫ)
// Единый бэкенд для бесплатного каскада ИИ, очистки голоса, помощника, Whisper
// и единого ключа поддержки Supporter (EXPR-XXXX-XXXX) на базе Cloudflare D1.
// ============================================================================

data class CloudQuotaBucket(val used: Int = 0, val limit: Int = 0) {
    val remaining: Int get() = (limit - used).coerceAtLeast(0)
}

data class CloudDeviceBinding(
    val deviceId: String,
    val deviceLabel: String,
    val firstApp: String,
    val boundAt: String,
    val lastSeenAt: String
)

data class CloudProModel(
    val id: String,
    val name: String,
    val nameEn: String = name,
    val subtitleRu: String = "",
    val subtitleEn: String = "",
    val icon: String = "auto"
)

/** Серверная конфигурация тарифа и лимитов — обновляется с Cloudflare без пересборки APK. */
data class CloudSupportOffer(
    val priceRub: Int = 150,
    val starsRatePrice: Int = 100,
    val minStars: Int = 100,
    val packCredits: Int = 2000,
    val whisperMinutes: Int = 60,
    val freeDailyText: Int = 30,
    val freeDailyAssistant: Int = 10,
    val freeDailyLauncher: Int = 10,
    val freeDailyWhisperMin: Int = 3,
    val maxFreeChars: Int = 2500,
    val maxProChars: Int = 8000
) {
    val freeDailyKeyboardTotal: Int get() = freeDailyText + freeDailyAssistant
}

data class CloudSupporterStatus(
    val active: Boolean = false,
    val isSupporter: Boolean = false,
    val tgLinked: Boolean = false,
    val supporterNumber: Int = 0,
    val displayName: String = "",
    val username: String = "",
    val badgePublic: Boolean = true,
    val isOg: Boolean = false,
    val botUsername: String = "",
    val backupUpdatedAt: String = "",
    val keyCode: String = "",
    val packCredits: Int = 0,
    val whisperSeconds: Int = 0,
    val maxDevices: Int = 5,
    val devices: List<CloudDeviceBinding> = emptyList(),
    val kbText: CloudQuotaBucket = CloudQuotaBucket(0, 30),
    val kbAssistant: CloudQuotaBucket = CloudQuotaBucket(0, 10),
    val launcherAi: CloudQuotaBucket = CloudQuotaBucket(0, 10),
    val whisperSec: CloudQuotaBucket = CloudQuotaBucket(0, 180),
    val proModels: List<CloudProModel> = emptyList(),
    val supportOffer: CloudSupportOffer = CloudSupportOffer()
)

data class HallOfFameEntry(
    val supporterNumber: Int,
    val displayName: String,
    val username: String = "",
    val isOg: Boolean = false
)

data class HallOfFameState(
    val totalSupporters: Int = 0,
    val entries: List<HallOfFameEntry> = emptyList(),
    val loaded: Boolean = false
)

data class TgAuthSession(
    val token: String,
    val botUsername: String,
    val deepLink: String,
    val expiresInSec: Int
)

data class CloudToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

data class CloudAiReply(
    val text: String,
    val toolCalls: List<CloudToolCall> = emptyList(),
    val provider: String = "",
    val model: String = "",
    val tier: String = "free"
)

object ExpressiveCloud {
    /**
     * Общий международный домен Cloudflare Worker экосистемы Expressive (Клавиатура + Лаунчер + Виджеты).
     * Работает стабильно во всех регионах без VPN (включая РФ/СНГ/Европу/США).
     */
    const val DEFAULT_WORKER_URL = "https://ai.expressivelauncher.dpdns.org"

    const val APP_ID = "keyboard"
    private const val APP_CLIENT_HEADER = "expressive-keyboard"
    const val PREF_DEVICE_ID = "cloud_device_id"
    const val PREF_SUPPORTER_KEY = "supporter_key"
    const val PREF_WORKER_URL = "cloud_worker_url"
    const val PREF_IS_SUPPORTER = "cloud_is_supporter"
    const val PREF_SUPPORTER_NUM = "cloud_supporter_num"
    const val PREF_SUPPORTER_NAME = "cloud_supporter_name"
    const val PREF_SUPPORTER_TG = "cloud_supporter_tg"
    private const val PREF_OFFER_CACHE = "cloud_support_offer_json"

    private val _status = MutableStateFlow(CloudSupporterStatus())
    val status: StateFlow<CloudSupporterStatus> = _status.asStateFlow()

    private val _hallOfFame = MutableStateFlow(HallOfFameState())
    val hallOfFame: StateFlow<HallOfFameState> = _hallOfFame.asStateFlow()

    @Volatile private var cachedSupporterFlag: Boolean? = null

    fun isCachedSupporter(context: Context): Boolean {
        if (_status.value.isSupporter) return true
        cachedSupporterFlag?.let { return it }
        return runCatching {
            context.getSharedPreferences(KeyboardPrefs.PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_IS_SUPPORTER, false)
        }.getOrDefault(false).also { cachedSupporterFlag = it }
    }

    fun cachedSupporterNumber(context: Context): Int {
        val live = _status.value.supporterNumber
        if (live > 0) return live
        return context.getSharedPreferences(KeyboardPrefs.PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_SUPPORTER_NUM, 0)
    }

    fun cachedDisplayName(context: Context): String {
        val live = _status.value.displayName
        if (live.isNotBlank()) return live
        return context.getSharedPreferences(KeyboardPrefs.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_SUPPORTER_NAME, "").orEmpty()
    }

    fun hydrateFromCache(context: Context) {
        if (_status.value.active) return
        val p = context.getSharedPreferences(KeyboardPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val isSup = runCatching { p.getBoolean(PREF_IS_SUPPORTER, false) }.getOrDefault(false)
        cachedSupporterFlag = isSup
        val num = runCatching { p.getInt(PREF_SUPPORTER_NUM, 0) }.getOrDefault(0)
        val name = runCatching { p.getString(PREF_SUPPORTER_NAME, "").orEmpty() }.getOrDefault("")
        val tg = runCatching { p.getBoolean(PREF_SUPPORTER_TG, false) }.getOrDefault(false)
        val cachedOffer = runCatching {
            p.getString(PREF_OFFER_CACHE, null)?.takeIf { it.isNotBlank() }?.let { parseOffer(JSONObject(it)) }
        }.getOrNull()
        if (isSup || tg || cachedOffer != null) {
            _status.value = _status.value.copy(
                active = isSup || tg,
                isSupporter = isSup,
                tgLinked = tg,
                supporterNumber = num,
                displayName = name,
                isOg = isSup && num in 1..500,
                supportOffer = cachedOffer ?: _status.value.supportOffer
            )
        }
    }

    private fun persistBadgeCache(context: Context, st: CloudSupporterStatus) {
        cachedSupporterFlag = st.isSupporter
        val offerJson = JSONObject()
            .put("priceRub", st.supportOffer.priceRub)
            .put("starsRatePrice", st.supportOffer.starsRatePrice)
            .put("minStars", st.supportOffer.minStars)
            .put("packCredits", st.supportOffer.packCredits)
            .put("whisperMinutes", st.supportOffer.whisperMinutes)
            .put("freeDailyText", st.supportOffer.freeDailyText)
            .put("freeDailyAssistant", st.supportOffer.freeDailyAssistant)
            .put("freeDailyLauncher", st.supportOffer.freeDailyLauncher)
            .put("freeDailyWhisperMin", st.supportOffer.freeDailyWhisperMin)
            .put("maxFreeChars", st.supportOffer.maxFreeChars)
            .put("maxProChars", st.supportOffer.maxProChars)
            .toString()
        context.getSharedPreferences(KeyboardPrefs.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(PREF_IS_SUPPORTER, st.isSupporter)
            .putInt(PREF_SUPPORTER_NUM, st.supporterNumber)
            .putString(PREF_SUPPORTER_NAME, st.displayName)
            .putBoolean(PREF_SUPPORTER_TG, st.tgLinked)
            .putString(PREF_OFFER_CACHE, offerJson)
            .apply()
    }

    @Volatile
    private var lastPrewarmMs = 0L

    /**
     * Фоновый прогрев DNS + TLS к Worker (например, в момент начала записи голоса): к моменту отправки
     * аудио/текста соединение уже открыто в пуле, что экономит 0,5–1 с на мобильной сети.
     */
    suspend fun prewarm(context: Context) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastPrewarmMs < 30_000L) return@withContext
        lastPrewarmMs = now
        runCatching {
            val conn = (URL("${workerUrl(context)}/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 4_000
                setRequestProperty("User-Agent", "ExpressiveKeyboard/11.3.3 (Android)")
            }
            try {
                conn.responseCode
                conn.inputStream?.use { it.readBytes() }
            } finally {
                conn.disconnect()
            }
        }
    }

    fun workerUrl(context: Context, settings: KeyboardSettings? = null): String {
        val custom = settings?.cloudWorkerUrl?.trim()
            ?: KeyboardPrefs.current(context).cloudWorkerUrl.trim()
        // Игнорируем устаревшие *.workers.dev адреса, которые могли сохраниться в тестовой сборке
        val effective = if (custom.contains("expressive-ai-worker", ignoreCase = true) && custom.endsWith(".workers.dev", ignoreCase = true)) {
            ""
        } else custom
        val raw = effective.ifBlank { DEFAULT_WORKER_URL }.trimEnd('/')
        return if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
    }

    /** Стабильный анонимный идентификатор устройства (хранится зашифрованным в Android Keystore). */
    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences(KeyboardPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(PREF_DEVICE_ID, null)?.trim().orEmpty()
        val existing = SecretBox.decrypt(raw).trim()
        if (existing.length in 8..128) {
            if (raw.isNotEmpty() && !raw.startsWith("enc1:")) {
                val enc = SecretBox.encrypt(existing)
                if (enc != raw) prefs.edit().putString(PREF_DEVICE_ID, enc).apply()
            }
            return existing
        }
        val generated = "expr-${UUID.randomUUID()}"
        prefs.edit().putString(PREF_DEVICE_ID, SecretBox.encrypt(generated)).apply()
        return generated
    }

    fun supporterKey(context: Context): String {
        val prefs = context.getSharedPreferences(KeyboardPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(PREF_SUPPORTER_KEY, "") ?: ""
        return SecretBox.decrypt(raw).trim()
    }

    fun saveSupporterKey(context: Context, key: String, isSupporter: Boolean) {
        val clean = normalizeKey(key) ?: key.trim().uppercase()
        KeyboardPrefs.edit(context) {
            putString(PREF_SUPPORTER_KEY, if (clean.isEmpty()) "" else SecretBox.encrypt(clean))
            putBoolean(PREF_IS_SUPPORTER, isSupporter)
        }
    }

    fun normalizeKey(raw: String): String? {
        val compact = raw.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (compact.length == 12 && compact.startsWith("EXPR")) {
            return "EXPR-${compact.substring(4, 8)}-${compact.substring(8, 12)}"
        }
        val trimmed = raw.trim().uppercase()
        return if (Regex("^EXPR-[A-Z0-9]{4}-[A-Z0-9]{4}$").matches(trimmed)) trimmed else null
    }

    /**
     * Пробует подхватить ключ Supporter из соседних приложений экосистемы Expressive
     * (Launcher / Widgets), если они подписаны тем же ключом (signature permission).
     */
    fun syncFromSiblingApps(context: Context): String? {
        val current = supporterKey(context)
        if (current.isNotBlank()) return current
        val siblingAuthorities = listOf(
            "com.example.expressivelauncher.supporter.sync",
            "com.expressive.launcher.supporter.sync",
            "com.expressive.widgets.supporter.sync"
        )
        for (auth in siblingAuthorities) {
            val found = runCatching {
                context.contentResolver.query(Uri.parse("content://$auth/status"), null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val key = c.getString(c.getColumnIndexOrThrow("key_code")).orEmpty()
                        val sup = c.getInt(c.getColumnIndexOrThrow("is_supporter")) == 1
                        if (key.isNotBlank()) {
                            saveSupporterKey(context, key, sup)
                            key
                        } else null
                    } else null
                }
            }.getOrNull()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    fun requestTextOrVoice(
        context: Context,
        task: String,
        text: String,
        mode: String = "proofread",
        instruction: String = "",
        lang: String = "ru"
    ): CloudAiReply {
        val base = workerUrl(context)
        val devId = deviceId(context)
        val supKey = supporterKey(context)
        val prefModel = KeyboardPrefs.current(context).proAiModel.trim()
        val body = JSONObject()
            .put("app", APP_ID)
            .put("task", task)
            .put("deviceId", devId)
            .put("lang", lang)
            .put("text", text)
            .put("mode", mode)
        if (instruction.isNotBlank()) body.put("instruction", instruction)
        if (supKey.isNotBlank()) body.put("supporterKey", supKey)
        if (prefModel.isNotBlank() && prefModel != "auto") body.put("preferredModel", prefModel)

        val root = postJson("$base/v1/ai", body, devId, supKey)
        updateQuotaFromResponse(root.optJSONObject("quota"))
        val out = root.optString("text", "").trim()
        if (out.isEmpty()) throw IllegalStateException(tr("Пустой ответ облака"))
        return CloudAiReply(
            text = out,
            provider = root.optString("provider", ""),
            model = root.optString("model", ""),
            tier = root.optString("tier", "free")
        )
    }

    suspend fun requestAssistant(
        context: Context,
        messages: JSONArray,
        diagnostics: JSONObject,
        tools: JSONArray
    ): Result<CloudAiReply> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val supKey = supporterKey(context)
            val prefModel = KeyboardPrefs.current(context).proAiModel.trim()
            val body = JSONObject()
                .put("app", APP_ID)
                .put("task", "assistant")
                .put("deviceId", devId)
                .put("messages", messages)
                .put("diagnostics", diagnostics)
                .put("tools", tools)
            if (supKey.isNotBlank()) body.put("supporterKey", supKey)
            if (prefModel.isNotBlank() && prefModel != "auto") body.put("preferredModel", prefModel)

            val root = postJson("$base/v1/ai", body, devId, supKey, timeoutMs = 24_000)
            updateQuotaFromResponse(root.optJSONObject("quota"))

            val toolCallsArr = root.optJSONArray("toolCalls")
            val calls = buildList {
                if (toolCallsArr != null) {
                    for (i in 0 until toolCallsArr.length()) {
                        val o = toolCallsArr.optJSONObject(i) ?: continue
                        val fn = o.optJSONObject("function") ?: continue
                        add(
                            CloudToolCall(
                                id = o.optString("id", "call_$i"),
                                name = fn.optString("name", ""),
                                argumentsJson = fn.optString("arguments", "{}")
                            )
                        )
                    }
                }
            }

            CloudAiReply(
                text = root.optString("text", "").trim(),
                toolCalls = calls,
                provider = root.optString("provider", ""),
                model = root.optString("model", ""),
                tier = root.optString("tier", "free")
            )
        }
    }

    suspend fun transcribeWhisper(
        context: Context,
        audioFile: File,
        lang: String,
        cleanAfter: Boolean,
        onRaw: (suspend (String) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val supKey = supporterKey(context)
            val prefModel = KeyboardPrefs.current(context).proAiModel.trim()
            val bytes = audioFile.readBytes()
            val conn = (URL("$base/v1/whisper").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 28_000
                setRequestProperty("User-Agent", "ExpressiveKeyboard/11.3.3 (Android)")
                setRequestProperty("Content-Type", "audio/mp4")
                setRequestProperty("X-Device-Id", devId)
                applyCloudAuthHeaders(this, "POST", "$base/v1/whisper", devId)
                if (supKey.isNotBlank()) setRequestProperty("X-Supporter-Key", supKey)
                if (lang.isNotBlank()) setRequestProperty("X-Lang", lang)
                if (prefModel.isNotBlank() && prefModel != "auto") setRequestProperty("X-Preferred-Model", prefModel)
                setRequestProperty("X-Clean-After", if (cleanAfter) "1" else "0")
                if (cleanAfter && onRaw != null) setRequestProperty("X-Stream", "1")
            }
            try {
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                val isStream = code in 200..299 && conn.contentType.orEmpty().contains("event-stream")
                if (isStream) {
                    // Сначала приходит сырой текст (сразу вставляем), затем очищенный — в том же запросе
                    var rawText = ""
                    var cleanText: String? = null
                    var event = ""
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            when {
                                line.startsWith("event:") -> event = line.substring(6).trim()
                                line.startsWith("data:") -> {
                                    val obj = runCatching { JSONObject(line.substring(5).trim()) }.getOrNull() ?: continue
                                    updateQuotaFromResponse(obj.optJSONObject("quota"))
                                    val t = obj.optString("text", "").trim()
                                    if (event == "raw") {
                                        rawText = t
                                        if (t.isNotEmpty()) withContext(Dispatchers.Main) { onRaw?.invoke(t) }
                                    } else if (event == "clean") {
                                        cleanText = t
                                    }
                                }
                            }
                        }
                    }
                    return@runCatching (cleanText?.takeIf { it.isNotEmpty() } ?: rawText)
                }
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                val root = runCatching { JSONObject(raw) }.getOrNull()
                if (code !in 200..299 || root?.optBoolean("ok", false) != true) {
                    val msg = root?.optString("error").orEmpty().ifBlank { "HTTP $code" }
                    throw IllegalStateException(msg)
                }
                updateQuotaFromResponse(root.optJSONObject("quota"))
                root.optString("text", "").trim()
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun activateSupporter(context: Context, rawKey: String): Result<CloudSupporterStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val norm = normalizeKey(rawKey)
                ?: throw IllegalArgumentException(tr("Неверный формат ключа. Нужен вид EXPR-XXXX-XXXX"))
            val base = workerUrl(context)
            val devId = deviceId(context)
            val label = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            val body = JSONObject()
                .put("keyCode", norm)
                .put("deviceId", devId)
                .put("app", APP_ID)
                .put("deviceLabel", label)

            val root = postJson("$base/v1/supporter/activate", body, devId, norm)
            val parsed = parseStatus(root.optJSONObject("status") ?: JSONObject())
            saveSupporterKey(context, parsed.keyCode.ifBlank { norm }, parsed.isSupporter)
            persistBadgeCache(context, parsed)
            _status.value = parsed
            parsed
        }
    }

    suspend fun refreshStatus(context: Context): Result<CloudSupporterStatus> = withContext(Dispatchers.IO) {
        runCatching {
            hydrateFromCache(context)
            syncFromSiblingApps(context)
            val base = workerUrl(context)
            val devId = deviceId(context)
            val supKey = supporterKey(context)
            val q = "deviceId=${URLEncoder.encode(devId, "UTF-8")}&app=$APP_ID" +
                if (supKey.isNotBlank()) "&key=${URLEncoder.encode(supKey, "UTF-8")}" else ""
            val root = getJson("$base/v1/supporter/status?$q", devId, supKey)
            val parsed = parseStatus(root.optJSONObject("status") ?: JSONObject())
            if (parsed.keyCode.isNotBlank()) {
                saveSupporterKey(context, parsed.keyCode, parsed.isSupporter)
            }
            persistBadgeCache(context, parsed)
            _status.value = parsed
            parsed
        }
    }

    suspend fun startTelegramAuth(context: Context): Result<TgAuthSession> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val label = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            val body = JSONObject()
                .put("deviceId", devId)
                .put("app", APP_ID)
                .put("deviceLabel", label)
            val root = postJson("$base/v1/auth/start", body, devId, "")
            TgAuthSession(
                token = root.optString("token", ""),
                botUsername = root.optString("botUsername", ""),
                deepLink = root.optString("deepLink", ""),
                expiresInSec = root.optInt("expiresInSec", 600)
            )
        }
    }

    suspend fun pollTelegramAuth(context: Context, token: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val q = "token=${URLEncoder.encode(token, "UTF-8")}&deviceId=${URLEncoder.encode(devId, "UTF-8")}&app=$APP_ID"
            val root = getJson("$base/v1/auth/poll?$q", devId, "")
            val authStatus = root.optString("authStatus", "pending")
            if (authStatus == "approved") {
                val stObj = root.optJSONObject("status")
                if (stObj != null) {
                    val parsed = parseStatus(stObj)
                    persistBadgeCache(context, parsed)
                    _status.value = parsed
                }
            }
            authStatus
        }
    }

    suspend fun unbindTelegramDevice(context: Context, targetDeviceId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val body = JSONObject()
                .put("deviceId", devId)
                .put("targetDeviceId", targetDeviceId)
            postJson("$base/v1/supporter/tg-unbind", body, devId, "")
            refreshStatus(context)
            Unit
        }
    }

    suspend fun updateProfile(
        context: Context,
        displayName: String? = null,
        badgePublic: Boolean? = null
    ): Result<CloudSupporterStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val body = JSONObject()
                .put("deviceId", devId)
                .put("app", APP_ID)
            if (displayName != null) body.put("displayName", displayName)
            if (badgePublic != null) body.put("badgePublic", badgePublic)
            val root = postJson("$base/v1/supporter/profile", body, devId, "")
            val parsed = parseStatus(root.optJSONObject("status") ?: JSONObject())
            persistBadgeCache(context, parsed)
            _status.value = parsed
            fetchHallOfFame(context)
            parsed
        }
    }

    suspend fun fetchHallOfFame(context: Context, limit: Int = 60): Result<HallOfFameState> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val root = getJson("$base/v1/supporter/hall-of-fame?limit=$limit", devId, "")
            val arr = root.optJSONArray("entries")
            val entries = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val e = arr.optJSONObject(i) ?: continue
                        add(
                            HallOfFameEntry(
                                supporterNumber = e.optInt("supporterNumber", 0),
                                displayName = e.optString("displayName", ""),
                                username = e.optString("username", ""),
                                isOg = e.optBoolean("isOg", false)
                            )
                        )
                    }
                }
            }
            val next = HallOfFameState(
                totalSupporters = root.optInt("totalSupporters", entries.size),
                entries = entries,
                loaded = true
            )
            _hallOfFame.value = next
            next
        }
    }

    suspend fun uploadBackup(context: Context): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val payload = KeyboardPrefs.exportJson(context)
            val body = JSONObject()
                .put("deviceId", devId)
                .put("app", APP_ID)
                .put("payload", payload)
            val root = postJson("$base/v1/supporter/backup", body, devId, supporterKey(context))
            val updatedAt = root.optString("updatedAt", "")
            if (updatedAt.isNotBlank()) {
                _status.value = _status.value.copy(backupUpdatedAt = updatedAt)
            }
            updatedAt
        }
    }

    suspend fun restoreBackup(context: Context): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val q = "deviceId=${URLEncoder.encode(devId, "UTF-8")}&app=$APP_ID"
            val root = getJson("$base/v1/supporter/backup?$q", devId, supporterKey(context))
            val payload = root.optString("payload", "")
            if (payload.isBlank()) throw IllegalStateException(tr("В облаке пока нет сохранённой копии"))
            KeyboardPrefs.importJson(context, payload)
        }
    }

    private val cloudSecretKeyBytes: ByteArray by lazy {
        val blob = BuildConfig.CLOUD_AUTH_BLOB.trim()
        if (blob.length < 2 || blob.length % 2 != 0) return@lazy ByteArray(0)
        val mask = java.security.MessageDigest.getInstance("SHA-256")
            .digest("expressive.cloud.mask.v1:com.expressive.keyboard".toByteArray(Charsets.UTF_8))
        val out = ByteArray(blob.length / 2)
        for (i in out.indices) {
            val v = blob.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return@lazy ByteArray(0)
            out[i] = (v xor (mask[i % mask.size].toInt() and 0xFF)).toByte()
        }
        out
    }

    /** Подписывает каждый запрос к Expressive Cloud с помощью HMAC-SHA256 + timestamp + nonce. */
    internal fun applyCloudAuthHeaders(
        conn: HttpURLConnection,
        method: String,
        fullUrl: String,
        deviceId: String
    ) {
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val nonce = UUID.randomUUID().toString().replace("-", "").take(16)
        val path = runCatching { URL(fullUrl).path }.getOrDefault("/").trimEnd('/').ifEmpty { "/" }
        val cleanDev = deviceId.trim()
        conn.setRequestProperty("X-App-Client", APP_CLIENT_HEADER)
        conn.setRequestProperty("X-App-Ts", ts)
        conn.setRequestProperty("X-App-Nonce", nonce)
        val secret = cloudSecretKeyBytes
        if (secret.isNotEmpty()) {
            val canonical = "v1\n$APP_CLIENT_HEADER\n$ts\n$nonce\n${method.uppercase()}\n$path\n$cleanDev"
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(javax.crypto.spec.SecretKeySpec(secret, "HmacSHA256"))
            val sig = mac.doFinal(canonical.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
            conn.setRequestProperty("X-App-Sig", sig)
        }
    }

    private fun getJson(url: String, deviceId: String, supporterKey: String, timeoutMs: Int = 12_000): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "ExpressiveKeyboard/11.3.3 (Android)")
            setRequestProperty("X-Device-Id", deviceId)
            applyCloudAuthHeaders(this, "GET", url, deviceId)
            if (supporterKey.isNotBlank()) setRequestProperty("X-Supporter-Key", supporterKey)
        }
        try {
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            val root = runCatching { JSONObject(raw) }.getOrNull()
            if (code !in 200..299 || root?.optBoolean("ok", false) != true) {
                val err = root?.optString("error").orEmpty().ifBlank { "HTTP $code" }
                throw IllegalStateException(err)
            }
            return root
        } finally {
            conn.disconnect()
        }
    }

    suspend fun unbindDevice(context: Context, keyCode: String, targetDeviceId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = workerUrl(context)
            val devId = deviceId(context)
            val body = JSONObject()
                .put("keyCode", keyCode)
                .put("targetDeviceId", targetDeviceId)
            postJson("$base/v1/supporter/unbind", body, devId, keyCode)
            if (targetDeviceId == devId) {
                saveSupporterKey(context, "", false)
            }
            refreshStatus(context)
            Unit
        }
    }

    private fun postJson(
        url: String,
        body: JSONObject,
        deviceId: String,
        supporterKey: String,
        timeoutMs: Int = 18_000
    ): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "ExpressiveKeyboard/11.3.3 (Android)")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("X-Device-Id", deviceId)
            applyCloudAuthHeaders(this, "POST", url, deviceId)
            if (supporterKey.isNotBlank()) setRequestProperty("X-Supporter-Key", supporterKey)
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            val root = runCatching { JSONObject(raw) }.getOrNull()
            if (code !in 200..299 || root?.optBoolean("ok", false) != true) {
                val err = root?.optString("error").orEmpty().ifBlank { "HTTP $code" }
                if (root?.optString("code") == "QUOTA_EXCEEDED") {
                    updateQuotaFromResponse(root.optJSONObject("quota"))
                }
                throw IllegalStateException(err)
            }
            return root
        } finally {
            conn.disconnect()
        }
    }

    /** True, если облачный текстовый ИИ ещё имеет лимит (либо статус ещё не загружен). */
    fun hasTextQuota(): Boolean {
        val s = _status.value
        if (s.packCredits > 0) return true
        if (s.kbText.limit > 0 && s.kbText.used >= s.kbText.limit) return false
        return true
    }

    private fun updateQuotaFromResponse(q: JSONObject?) {
        if (q == null) return
        val cur = _status.value
        val bucket = q.optString("bucket", "")
        val used = q.optInt("used", 0)
        val limit = q.optInt("limit", 0)
        val next = cur.copy(
            isSupporter = q.optBoolean("isSupporter", cur.isSupporter),
            packCredits = q.optInt("packCredits", cur.packCredits),
            whisperSeconds = q.optInt("whisperSeconds", cur.whisperSeconds),
            kbText = if (bucket == "kb_text") CloudQuotaBucket(used, limit) else cur.kbText,
            kbAssistant = if (bucket == "kb_assistant") CloudQuotaBucket(used, limit) else cur.kbAssistant,
            launcherAi = if (bucket == "launcher_ai") CloudQuotaBucket(used, limit) else cur.launcherAi,
            whisperSec = if (bucket == "whisper_sec") CloudQuotaBucket(used, limit) else cur.whisperSec
        )
        _status.value = next
    }

    private fun parseOffer(o: JSONObject?): CloudSupportOffer {
        if (o == null) return CloudSupportOffer()
        return CloudSupportOffer(
            priceRub = o.optInt("priceRub", 150).coerceAtLeast(1),
            starsRatePrice = o.optInt("starsRatePrice", 100).coerceAtLeast(1),
            minStars = o.optInt("minStars", 100).coerceAtLeast(1),
            packCredits = o.optInt("packCredits", 2000).coerceAtLeast(1),
            whisperMinutes = o.optInt("whisperMinutes", 60).coerceAtLeast(1),
            freeDailyText = o.optInt("freeDailyText", 30).coerceAtLeast(1),
            freeDailyAssistant = o.optInt("freeDailyAssistant", 10).coerceAtLeast(1),
            freeDailyLauncher = o.optInt("freeDailyLauncher", 10).coerceAtLeast(1),
            freeDailyWhisperMin = o.optInt("freeDailyWhisperMin", 3).coerceAtLeast(1),
            maxFreeChars = o.optInt("maxFreeChars", 2500).coerceAtLeast(500),
            maxProChars = o.optInt("maxProChars", 8000).coerceAtLeast(1000)
        )
    }

    private fun parseStatus(o: JSONObject): CloudSupporterStatus {
        val daily = o.optJSONObject("daily")
        fun parseBucket(name: String, defLimit: Int): CloudQuotaBucket {
            val b = daily?.optJSONObject(name) ?: return CloudQuotaBucket(0, defLimit)
            return CloudQuotaBucket(b.optInt("used", 0), b.optInt("limit", defLimit))
        }
        val devArr = o.optJSONArray("devices")
        val devices = buildList {
            if (devArr != null) {
                for (i in 0 until devArr.length()) {
                    val d = devArr.optJSONObject(i) ?: continue
                    add(
                        CloudDeviceBinding(
                            deviceId = d.optString("deviceId", ""),
                            deviceLabel = d.optString("deviceLabel", ""),
                            firstApp = d.optString("firstApp", ""),
                            boundAt = d.optString("boundAt", ""),
                            lastSeenAt = d.optString("lastSeenAt", "")
                        )
                    )
                }
            }
        }
        val modelsArr = o.optJSONArray("proModels")
        val proModels = buildList {
            if (modelsArr != null) {
                for (i in 0 until modelsArr.length()) {
                    val m = modelsArr.optJSONObject(i) ?: continue
                    val id = m.optString("id", "").trim()
                    val name = m.optString("name", "").trim()
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        add(
                            CloudProModel(
                                id = id,
                                name = name,
                                nameEn = m.optString("nameEn", name).ifBlank { name },
                                subtitleRu = m.optString("subtitleRu", ""),
                                subtitleEn = m.optString("subtitleEn", ""),
                                icon = m.optString("icon", "auto")
                            )
                        )
                    }
                }
            }
        }
        return CloudSupporterStatus(
            active = o.optBoolean("active", false),
            isSupporter = o.optBoolean("isSupporter", false),
            tgLinked = o.optBoolean("tgLinked", false),
            supporterNumber = o.optInt("supporterNumber", 0),
            displayName = o.optString("displayName", ""),
            username = o.optString("username", ""),
            badgePublic = o.optBoolean("badgePublic", true),
            isOg = o.optBoolean("isOg", false),
            botUsername = o.optString("botUsername", ""),
            backupUpdatedAt = o.optString("backupUpdatedAt", ""),
            keyCode = o.optString("keyCode", ""),
            packCredits = o.optInt("packCredits", 0),
            whisperSeconds = o.optInt("whisperSeconds", 0),
            maxDevices = o.optInt("maxDevices", 3),
            devices = devices,
            kbText = parseBucket("kbText", 30),
            kbAssistant = parseBucket("kbAssistant", 10),
            launcherAi = parseBucket("launcherAi", 10),
            whisperSec = parseBucket("whisperSec", 180),
            proModels = proModels,
            supportOffer = parseOffer(o.optJSONObject("supportOffer"))
        )
    }
}

/**
 * Защищённый signature-правом ContentProvider для автоматического обмена статусом
 * Supporter (EXPR-XXXX-XXXX) между приложениями экосистемы Expressive на одном устройстве.
 */
class SupporterSyncProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        val ctx = context ?: return null
        val cursor = MatrixCursor(arrayOf("key_code", "is_supporter", "device_id", "supporter_number", "display_name"))
        val key = ExpressiveCloud.supporterKey(ctx)
        val p = ctx.getSharedPreferences(KeyboardPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val isSup = runCatching { p.getBoolean(ExpressiveCloud.PREF_IS_SUPPORTER, false) }.getOrDefault(false)
        val num = runCatching { p.getInt(ExpressiveCloud.PREF_SUPPORTER_NUM, 0) }.getOrDefault(0)
        val name = runCatching { p.getString(ExpressiveCloud.PREF_SUPPORTER_NAME, "").orEmpty() }.getOrDefault("")
        cursor.addRow(arrayOf(key, if (isSup) 1 else 0, ExpressiveCloud.deviceId(ctx), num, name))
        return cursor
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.expressive.supporter"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
