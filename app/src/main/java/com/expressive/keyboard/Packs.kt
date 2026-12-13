package com.expressive.keyboard

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

// ============================================================================
// СКАЧИВАЕМЫЕ НАБОРЫ
// Стили эмодзи (3–4 МБ картинок каждый) и большой русский словарь не входят в APK. Они лежат архивами
// в релизе «packs» этого репозитория и скачиваются, когда нужны: стиль эмодзи — когда его выбрали,
// русский словарь — когда русский включён (если включено «Скачивать словарь автоматически»).
// Список архивов, их размеры и SHA-256 приходят из assets/packs/manifest.json (собирается packAssets
// в app/build.gradle.kts); скачанный архив без совпадения хэша не распаковывается.
// Файлы набора распаковываются в files/packs/root/<путь в assets> — AssetText и EmojiStyles читают их
// оттуда так же, как раньше из assets.
// ============================================================================

object Packs {
    class Pack(val id: String, val file: String, val sha256: String, val size: Long, val unpacked: Long)

    const val RU_DICT = "dict-ru"
    fun emojiPack(style: String) = "emoji-$style"
    /** Нейросеть ruBERT-tiny2 (модель и словарь токенов) — русский и английский. */
    const val AI_MODEL = "ai-model"
    /** Нейросеть sinhala-bert-small — сингальский. */
    const val AI_MODEL_SI = "ai-model-si"
    /** Движок ONNX Runtime под архитектуру телефона, или null, если для неё набора нет. */
    fun aiEngine(context: Context): String? =
        android.os.Build.SUPPORTED_ABIS.map { "ai-engine-$it" }.firstOrNull { pack(context, it) != null }
    /** Всё, что нужно для нейросетевых подсказок на этих языках: модели их языков и движок. */
    fun aiPacks(context: Context, langs: List<KeyboardLanguage>): List<String> =
        NeuralLM.modelPacks(langs) + listOfNotNull(aiEngine(context))

    /** Все наборы нейросети, какие есть на телефоне, — чтобы удалить их при выключении. */
    fun allAiPacks(context: Context): List<String> = NeuralLM.allModelPacks() + listOfNotNull(aiEngine(context))

    /** Меняется после установки или удаления набора: экраны и словари перечитывают данные. */
    var version by mutableIntStateOf(0)
        private set

    /** id → доля скачанного 0..1, пока набор скачивается. */
    var progress by mutableStateOf<Map<String, Float>>(emptyMap())
        private set

    /** id → текст последней ошибки скачивания. */
    var errors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + BackgroundErrors)
    private val running = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var manifest: Map<String, Pack>? = null

    fun manifest(context: Context): Map<String, Pack> = manifest ?: runCatching {
        val a = JSONArray(context.assets.open("packs/manifest.json").bufferedReader().use { it.readText() })
        (0 until a.length()).map { a.getJSONObject(it) }.associate {
            it.getString("id") to Pack(it.getString("id"), it.getString("file"), it.getString("sha256"), it.getLong("size"), it.optLong("unpacked"))
        }
    }.getOrDefault(emptyMap()).also { manifest = it }

    fun pack(context: Context, id: String): Pack? = manifest(context)[id]

    private fun dir(context: Context) = File(context.applicationContext.filesDir, "packs")
    fun root(context: Context) = File(dir(context), "root")
    private fun marker(context: Context, id: String) = File(dir(context), "$id.installed")

    /** Файл из набора по пути внутри assets ("emoji/noto/3.webp") или null, если его нет. */
    fun file(context: Context, assetPath: String): File? = File(root(context), assetPath).takeIf { it.isFile }

    /** Набор скачан (возможно, предыдущей версии — им всё равно можно пользоваться). */
    fun isInstalled(context: Context, id: String): Boolean = marker(context, id).exists()

    /** Скачан именно тот архив, что указан в этой версии приложения. */
    fun isCurrent(context: Context, id: String): Boolean {
        val p = pack(context, id) ?: return true
        return runCatching { marker(context, id).readText().trim() == p.sha256 }.getOrDefault(false)
    }

    /** Время последней установки набора — для сброса кэшей, построенных из его файлов. */
    fun stamp(context: Context, id: String): Long = marker(context, id).lastModified()

    fun isDownloading(id: String) = id in running

    /** Скачать набор в фоне, если его нет или он устарел. */
    fun ensure(context: Context, id: String, onDone: ((Result<Unit>) -> Unit)? = null) {
        val app = context.applicationContext
        if (pack(app, id) == null || isCurrent(app, id)) return
        scope.launch {
            val r = install(app, id)
            onDone?.let { cb -> withContext(Dispatchers.Main) { cb(r) } }
        }
    }

    suspend fun install(context: Context, id: String): Result<Unit> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val p = pack(app, id) ?: return@withContext Result.failure(IllegalStateException(tr("Набор не найден")))
        if (!running.add(id)) return@withContext Result.success(Unit)
        progress = progress + (id to 0f)
        errors = errors - id
        val tmpZip = File(dir(app), "$id.download")
        val tmpDir = File(dir(app), "$id.unpack")
        val result = runCatching {
            dir(app).mkdirs()
            download(p, tmpZip) { done -> progress = progress + (id to (done.toFloat() / p.size.coerceAtLeast(1)).coerceIn(0f, 1f)) }
            tmpDir.deleteRecursively()
            unzip(tmpZip, tmpDir)
            // модели и библиотеки нейросети читаются напрямую с диска — распаковываем их XZ сразу
            File(tmpDir, "ml").walkTopDown().filter { it.isFile && it.name.endsWith(".xz") }.forEach { f ->
                val dst = File(f.parentFile, f.name.removeSuffix(".xz"))
                org.tukaani.xz.XZInputStream(f.inputStream().buffered(1 shl 16)).use { input ->
                    dst.outputStream().buffered(1 shl 16).use { input.copyTo(it, 1 shl 16) }
                }
                f.delete()
            }
            // файлы переносятся по одному (rename атомарен): читатели видят либо старый файл, либо новый
            val root = root(app)
            tmpDir.walkTopDown().filter { it.isFile }.forEach { f ->
                val dst = File(root, f.relativeTo(tmpDir).path)
                dst.parentFile?.mkdirs()
                if (!f.renameTo(dst)) { f.copyTo(dst, overwrite = true); f.delete() }
            }
            marker(app, id).writeText(p.sha256)
            Unit
        }
        tmpZip.delete()
        tmpDir.deleteRecursively()
        running.remove(id)
        progress = progress - id
        result.onFailure { errors = errors + (id to (it.message ?: it.javaClass.simpleName)) }
        result.onSuccess { onInstalled(app, id) }
        result
    }

    fun delete(context: Context, id: String) {
        val app = context.applicationContext
        if (id in running) return
        marker(app, id).delete()
        when {
            id == RU_DICT -> listOf("ru_bi.txt.xz", "ru_tri.txt.xz", "ru_more.txt.xz").forEach { File(root(app), "dict/$it").delete() }
            id.startsWith("emoji-") -> File(root(app), "emoji/" + id.removePrefix("emoji-")).deleteRecursively()
            id == AI_MODEL -> listOf("rubert_tiny2_mlm_int8.onnx", "rubert_tiny2_vocab.txt").forEach { File(root(app), "ml/$it").delete() }
            id == AI_MODEL_SI -> listOf("sinhala_bert_small_int8.onnx", "sinhala_bert_small_vocab.txt").forEach { File(root(app), "ml/$it").delete() }
            id.startsWith("ai-engine-") -> File(root(app), "ml/lib/" + id.removePrefix("ai-engine-")).deleteRecursively()
        }
        scope.launch { onInstalled(app, id) }
    }

    private suspend fun onInstalled(app: Context, id: String) {
        when {
            id.startsWith("emoji-") -> EmojiStyles.forget(id.removePrefix("emoji-"))
            id == RU_DICT -> {
                Dictionaries.forgetBundled()
                withContext(Dispatchers.Main) { WordPredictorEngine.invalidate("ru") }
            }
            id == AI_MODEL || id == AI_MODEL_SI || id.startsWith("ai-engine-") -> NeuralLM.ensureLoaded(app)
        }
        withContext(Dispatchers.Main) { version++ }
    }

    private fun download(p: Pack, out: File, onProgress: (Long) -> Unit) {
        var url = URL("https://github.com/${Updater.REPO}/releases/download/packs/${p.file}")
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "ExpressiveKeyboard")
            }
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 5) {
                val next = conn.getHeaderField("Location") ?: throw IllegalStateException(tr("Ошибка {0}: {1}", "GitHub", code))
                conn.disconnect()
                url = URL(url, next)
                require(url.protocol == "https") { "insecure redirect" }
                continue
            }
            if (code != 200) {
                conn.disconnect()
                throw IllegalStateException(tr("Ошибка {0}: {1}", "GitHub", code))
            }
            break
        }
        val md = MessageDigest.getInstance("SHA-256")
        try {
            conn.inputStream.use { input ->
                out.outputStream().buffered(1 shl 16).use { o ->
                    val buf = ByteArray(1 shl 16)
                    var total = 0L
                    var last = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > p.size) throw IllegalStateException(tr("Файл повреждён"))
                        md.update(buf, 0, n)
                        o.write(buf, 0, n)
                        if (total - last > 128 * 1024) { last = total; onProgress(total) }
                    }
                }
            }
        } catch (e: java.io.IOException) {
            throw IllegalStateException(tr("Нет соединения с сервером"))
        } finally {
            conn.disconnect()
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (sha != p.sha256) throw IllegalStateException(tr("Файл повреждён"))
    }

    private fun unzip(zip: File, into: File) {
        val base = into.canonicalFile
        ZipInputStream(zip.inputStream().buffered(1 shl 16)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val dst = File(base, e.name).canonicalFile
                require(dst.path.startsWith(base.path + File.separator)) { "bad entry ${e.name}" }
                if (e.isDirectory) { dst.mkdirs(); continue }
                dst.parentFile?.mkdirs()
                dst.outputStream().use { z.copyTo(it) }
            }
        }
    }

    /** «3,4 МБ» */
    fun sizeLabel(bytes: Long): String = tr("{0} МБ", String.format(java.util.Locale.getDefault(), "%.1f", bytes / 1_048_576.0))
}
