package com.expressive.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Typeface as AndroidTypeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Загрузка, кэширование, импорт и упаковка ресурсов тем (фоновые изображения и шрифты .ttf/.otf),
 * хранящихся в поле "files" плагина (поддерживает inline base64 и ссылки @archive:).
 */
object ThemeAssets {
    private const val MAX_CACHE = 8
    private const val MAX_ASSET_BYTES = 16L * 1024 * 1024

    private val imageCache = ConcurrentHashMap<String, ImageBitmap>()
    private val imageOrder = ConcurrentLinkedDeque<String>()
    private val fontCache = ConcurrentHashMap<String, FontFamily>()
    private val fontOrder = ConcurrentLinkedDeque<String>()

    private fun touch(order: ConcurrentLinkedDeque<String>, key: String) {
        order.remove(key)
        order.addLast(key)
    }

    private fun <V : Any> putBounded(
        cache: ConcurrentHashMap<String, V>,
        order: ConcurrentLinkedDeque<String>,
        key: String,
        value: V
    ) {
        order.remove(key)
        order.addLast(key)
        cache[key] = value
        while (cache.size > MAX_CACHE) {
            val oldest = order.pollFirst() ?: break
            if (oldest != key) cache.remove(oldest)
        }
    }

    private fun resolveBytes(context: Context, pluginId: String, rawValue: String, limit: Long = MAX_ASSET_BYTES): ByteArray? {
        if (rawValue.isBlank()) return null
        val cleaned = if (rawValue.startsWith("data:") && rawValue.contains("base64,")) {
            rawValue.substringAfter("base64,")
        } else {
            rawValue
        }
        return runCatching { PluginArchive.bytes(context, pluginId, cleaned, limit) }.getOrNull()
    }

    /** Декодирует изображение из карты files плагина с даунсэмплингом и LRU-кэшем (до 8 записей). */
    fun decodeImage(
        context: Context,
        pluginId: String,
        files: Map<String, String>,
        assetPath: String,
        maxSide: Int = 1600
    ): ImageBitmap? {
        val rawValue = files[assetPath]?.takeIf { it.isNotBlank() } ?: return null
        val key = "$pluginId|$assetPath|${rawValue.hashCode()}"
        imageCache[key]?.let { cached ->
            touch(imageOrder, key)
            return cached
        }
        return runCatching {
            val bytes = resolveBytes(context, pluginId, rawValue, MAX_ASSET_BYTES) ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val srcW = bounds.outWidth
            val srcH = bounds.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var sample = 1
            val limit = maxSide.coerceAtLeast(64)
            while (max(srcW / (sample * 2), srcH / (sample * 2)) >= limit) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            val finalBmp = scaleDownIfNeeded(decoded, limit)
            val img = finalBmp.asImageBitmap()
            putBounded(imageCache, imageOrder, key, img)
            img
        }.getOrNull()
    }

    /** Декодирует шрифт (.ttf/.otf) из карты files плагина с кэшированием на диск и в память (до 8 записей). */
    fun decodeFont(
        context: Context,
        pluginId: String,
        files: Map<String, String>,
        assetPath: String
    ): FontFamily? {
        val rawValue = files[assetPath]?.takeIf { it.isNotBlank() } ?: return null
        val key = "$pluginId|$assetPath|${rawValue.hashCode()}"
        fontCache[key]?.let { cached ->
            touch(fontOrder, key)
            return cached
        }
        return runCatching {
            val bytes = resolveBytes(context, pluginId, rawValue, MAX_ASSET_BYTES) ?: return null
            val hash = sha256Short(bytes)
            val dir = File(context.cacheDir, "theme_fonts").apply { mkdirs() }
            val fontFile = File(dir, "$hash.ttf")
            if (!fontFile.isFile || fontFile.length() != bytes.size.toLong()) {
                val tmp = File(dir, "$hash.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(fontFile)) {
                    fontFile.writeBytes(bytes)
                    tmp.delete()
                }
            }
            val tf = AndroidTypeface.createFromFile(fontFile)
            val family = FontFamily(tf)
            putBounded(fontCache, fontOrder, key, family)
            family
        }.getOrNull()
    }

    /** Извлекает встроенный аудиофайл темы в cacheDir для загрузки в SoundPool. */
    fun decodeSoundFile(
        context: Context,
        pluginId: String,
        files: Map<String, String>,
        assetPath: String
    ): File? {
        val rawValue = files[assetPath]?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val bytes = resolveBytes(context, pluginId, rawValue, 2 * 1024 * 1024) ?: return null
            if (bytes.isEmpty()) return null
            val hash = sha256Short(bytes)
            val dir = File(context.cacheDir, "theme_sounds").apply { mkdirs() }
            val ext = assetPath.substringAfterLast('.', "aud").filter { it.isLetterOrDigit() }.take(5).ifEmpty { "aud" }
            val file = File(dir, "$hash.$ext")
            if (!file.isFile || file.length() != bytes.size.toLong()) {
                val tmp = File(dir, "$hash.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) {
                    file.writeBytes(bytes)
                    tmp.delete()
                }
            }
            file
        }.getOrNull()
    }

    /** Импортирует короткий аудиофайл (до 1 МБ) из URI в base64 для встраивания в тему. */
    fun importSoundToBase64(
        context: Context,
        uri: Uri,
        maxBytes: Int = 1_048_576
    ): Result<Pair<String, String>> = runCatching {
        val displayName = queryDisplayName(context, uri)
            ?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "key_sound.wav"
        val bytes = requireNotNull(context.contentResolver.openInputStream(uri)) { "Не удалось открыть аудиофайл" }.use { input ->
            val out = ByteArrayOutputStream()
            PluginArchive.copy(input, out, maxBytes.toLong())
            out.toByteArray()
        }
        require(bytes.isNotEmpty()) { "Аудиофайл пустой" }
        displayName to Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    /** Импортирует изображение из URI, уменьшает до maxSide и кодирует в base64 (PNG при наличии прозрачности, иначе JPEG). */
    fun importImageToBase64(
        context: Context,
        uri: Uri,
        maxSide: Int = 1280,
        jpegQuality: Int = 84
    ): Result<String> = runCatching {
        val limit = maxSide.coerceAtLeast(64)
        val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val longest = max(w, h)
                if (longest > limit) {
                    val scale = limit.toFloat() / longest.toFloat()
                    decoder.setTargetSize(
                        (w * scale).roundToInt().coerceAtLeast(1),
                        (h * scale).roundToInt().coerceAtLeast(1)
                    )
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            requireNotNull(context.contentResolver.openInputStream(uri)) { "Не удалось открыть изображение" }.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Не удалось декодировать изображение" }
            var sample = 1
            while (max(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) >= limit) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = requireNotNull(context.contentResolver.openInputStream(uri)) { "Не удалось открыть изображение" }.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: error("Не удалось декодировать изображение")
            scaleDownIfNeeded(raw, limit)
        }
        try {
            val out = ByteArrayOutputStream()
            val usePng = bitmap.hasAlpha() && hasTransparentPixels(bitmap)
            val format = if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val quality = if (usePng) 100 else jpegQuality.coerceIn(10, 100)
            require(bitmap.compress(format, quality, out)) { "Не удалось сжать изображение" }
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } finally {
            bitmap.recycle()
        }
    }

    /** Импортирует шрифт (.ttf/.otf) из URI, проверяет валидность через Typeface.Builder и возвращает Pair(имяФайла, base64). */
    fun importFontToBase64(
        context: Context,
        uri: Uri,
        maxBytes: Int = 3 * 1024 * 1024
    ): Result<Pair<String, String>> = runCatching {
        val displayName = queryDisplayName(context, uri)
            ?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "custom_font.ttf"

        val bytes = requireNotNull(context.contentResolver.openInputStream(uri)) { "Не удалось открыть файл шрифта" }.use { input ->
            val out = ByteArrayOutputStream()
            PluginArchive.copy(input, out, maxBytes.toLong())
            out.toByteArray()
        }
        require(bytes.isNotEmpty()) { "Файл шрифта пустой" }

        val temp = File.createTempFile("theme_font_validate_", ".ttf", context.cacheDir)
        try {
            temp.writeBytes(bytes)
            val validated = AndroidTypeface.Builder(temp).build()
            requireNotNull(validated) { "Файл не является корректным шрифтом (.ttf/.otf)" }
        } finally {
            temp.delete()
        }
        displayName to Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    /**
     * Экспортирует тему-плагин в .zip, совместимый с PluginArchive.prepare / PluginRepository.importFrom:
     * убирает "files" из plugin.json и записывает каждый ресурс бинарным файлом в архив.
     */
    fun exportThemeZip(context: Context, pluginJson: JSONObject, outFile: File): Result<File> = runCatching {
        val manifest = JSONObject(pluginJson.toString())
        val pluginId = manifest.optString("id")
        val filesObj = manifest.optJSONObject("files")
        manifest.remove("files")

        outFile.parentFile?.mkdirs()
        ZipOutputStream(outFile.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("plugin.json"))
            zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            if (filesObj != null) {
                val keys = filesObj.keys()
                while (keys.hasNext()) {
                    val rawKey = keys.next()
                    val entryName = rawKey.replace('\\', '/').trimStart('/')
                    if (entryName.isBlank() || entryName == "plugin.json" || entryName == "manifest.json" ||
                        entryName.split('/').any { it == ".." || it == "." }
                    ) continue
                    val rawValue = filesObj.optString(rawKey)
                    if (rawValue.isBlank()) continue

                    val archivedFile = if (rawValue.startsWith(PluginArchive.PREFIX) && pluginId.isNotBlank()) {
                        PluginArchive.file(context, pluginId, rawValue)
                    } else null

                    zip.putNextEntry(ZipEntry(entryName))
                    if (archivedFile != null) {
                        archivedFile.inputStream().use { it.copyTo(zip) }
                    } else {
                        val bytes = resolveBytes(context, pluginId, rawValue, PluginArchive.MAX_ZIP)
                            ?: error("Не удалось прочитать ресурс «$entryName»")
                        zip.write(bytes)
                    }
                    zip.closeEntry()
                }
            }
        }
        outFile
    }

    /** Очищает кэш изображений и шрифтов тем в памяти. */
    fun clearCache() {
        imageCache.clear()
        imageOrder.clear()
        fontCache.clear()
        fontOrder.clear()
    }

    private fun scaleDownIfNeeded(bmp: Bitmap, maxSide: Int): Bitmap {
        val longest = max(bmp.width, bmp.height)
        if (longest <= maxSide) return bmp
        val scale = maxSide.toFloat() / longest.toFloat()
        val tw = (bmp.width * scale).roundToInt().coerceAtLeast(1)
        val th = (bmp.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bmp, tw, th, true)
        if (scaled !== bmp) bmp.recycle()
        return scaled
    }

    private fun hasTransparentPixels(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return false
        val row = IntArray(w)
        val step = max(1, h / 64)
        var y = 0
        while (y < h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                if ((row[x] ushr 24) < 254) return true
            }
            y += step
        }
        return false
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun sha256Short(bytes: ByteArray): String = runCatching {
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .take(12)
            .joinToString("") { "%02x".format(it) }
    }.getOrElse { bytes.contentHashCode().toUInt().toString(16) }
}
