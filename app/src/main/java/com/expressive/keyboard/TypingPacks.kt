package com.expressive.keyboard

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Process
import android.os.storage.StorageManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.GZIPInputStream

/** No identifiers, settings, input or context are sent to the package host. */
internal object TypingPacks {
    private const val HOST = ExpressiveCloud.DEFAULT_WORKER_URL + "/typing/v1/"
    private const val KEY = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAytfDjBylniZkfYoZrhXghyPohKPnMgnKomi9BLYSBZ7W9lGFTz6LzsrAWJhh16H5/qBVbl1TcMm+R2usqWMlE2NZJT/HCbzJ503IekUECVAh3KpdteUBHOZ5GfvL1ie7z63sZd0QyFWMWiN4jsg5kFPe2B8UbSWfZAuAhCOlFymgv66+fOGjTl627y8+ERRhxQnF+UfcsFVBCCyMbDHVl2vw5guXpQaU5JMPulb1NT9qvC32mbACwmrouNpUF1jUFLP5VQ+uawEBhfreOMVdD/DZC0OmMxlMOMzWkFC7WU+0SVKR8XcX92xHXeXB3fAhSPXDcC6nICib1PixoYuEDQIDAQAB"
    private const val LIMIT = 170_000_000L
    private const val CACHE_LIMIT = 12_500_000L
    private const val WEEK = 7L * 24 * 60 * 60 * 1000
    private val codePattern = Regex("[a-z]{2,3}")
    private val hashPattern = Regex("[0-9a-f]{64}")
    // Only languages with an actual release package should start an automatic download.
    val available = "af alt ar as av az be bg bn br bs ca ceb ckb cs csb cv cy da dar de dsb el eo es et eu fa fi fr ga gd gl gn ha he hi hr hsb hu hy ia id io is it jv ka kab kk ko la lij ln lt lv mhr mk ml mn mr ms nl no oc os pl pt rn ro sah si sk sl sq sr su sv ta te th ti tk tl tr tt udm ug uk ur uz vi xal yi".split(' ').toSet()

    data class Entry(val code: String, val size: Int, val count: Int, val hash: String) {
        val name get() = "$code-${hash.take(16)}.pack"
    }

    class Data(val words: List<String>, val bigrams: BigramModel?, val trigrams: BigramModel?)

    internal fun catalog(bytes: ByteArray): Map<String, Entry> {
        val split = bytes.indexOf(10.toByte())
        require(split in 1..512 && bytes.size <= 64_000)
        val verifier = Signature.getInstance("SHA256withRSA")
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(KEY)))
        verifier.initVerify(key)
        verifier.update(bytes, split + 1, bytes.size - split - 1)
        require(verifier.verify(Base64.getDecoder().decode(bytes.copyOfRange(0, split))))
        return buildMap {
            bytes.decodeToString(split + 1, bytes.size).lineSequence().filter { it.isNotEmpty() }.forEach {
                val columns = it.split(' ')
                require(columns.size == 4)
                val (code, size, count, hash) = columns
                val e = Entry(code, size.toInt(), count.toInt(), hash)
                require(code.matches(codePattern) && hash.matches(hashPattern))
                require(e.size in 1..1_000_000 && e.count in 500..50_000)
                require(put(code, e) == null)
            }
        }
    }

    private fun limited(stream: InputStream, limit: Int): ByteArray = stream.use {
        val out = ByteArrayOutputStream()
        val block = ByteArray(16384)
        while (true) {
            val n = it.read(block)
            if (n < 0) break
            require(n <= limit - out.size())
            out.write(block, 0, n)
        }
        out.toByteArray()
    }

    internal fun parse(data: ByteArray, entry: Entry? = null): Data {
        if (entry != null) {
            require(data.size == entry.size)
            val hash = MessageDigest.getInstance("SHA-256").digest(data)
            require(hash.indices.all { i -> (hash[i].toInt() and 255) == entry.hash.substring(2*i, 2*i+2).toInt(16) })
        }
        val sections = limited(GZIPInputStream(data.inputStream()), 4_000_000)
            .decodeToString(throwOnInvalidSequence = true).split("\n#2\n", "\n#3\n")
        require(sections.size == 3)
        val words = sections[0].split('\n')
        require(words.size in 500..50_000 && (entry == null || words.size == entry.count))
        require(words.all { it.length in 1..64 && it.all(WordPredictorEngine::isWordChar) })
        fun model(text: String, triples: Boolean): BigramModel? {
            if (text.isBlank()) return null
            return BigramModel(ByteBuffer.wrap((text.trimEnd() + "\n").toByteArray()), triples)
        }
        return Data(words, model(sections[1], false), model(sections[2], true))
    }

    private fun dir(app: Context) = File(app.noBackupFilesDir, "typing-v1")
    private fun file(app: Context, code: String): File {
        require(code.matches(codePattern))
        return File(dir(app), "$code.pack")
    }

    fun installed(app: Context, code: String) = code in available && file(app, code).isFile
    fun fresh(app: Context, code: String) = installed(app, code) &&
        System.currentTimeMillis() - file(app, code).lastModified() in 0 until WEEK

    fun read(app: Context, code: String): Data? {
        if (!installed(app, code)) return null
        return runCatching { parse(limited(file(app, code).inputStream(), 1_000_000)) }.getOrNull()
    }

    private fun get(path: String, limit: Int): ByteArray {
        val connection = URL(HOST + path).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept-Encoding", "identity")
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            limited(connection.inputStream, limit)
        } finally {
            connection.disconnect()
        }
    }

    // Serialize installs. Loading an existing file can
    // proceed during a download, since rename publishes a complete file atomically.
    private val changes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val updates = kotlinx.coroutines.sync.Mutex()
    private var lastCatalog: Map<String, Entry>? = null
    private var catalogTime = 0L

    internal fun fits(used: Long, cache: Long, incoming: Long) =
        used in 0..LIMIT && cache in 0..CACHE_LIMIT && incoming in 1..1_000_000 &&
            used + incoming + 1_000_000 <= LIMIT && cache + incoming <= CACHE_LIMIT

    private fun usage(app: Context): Long {
        val stats = app.getSystemService(StorageStatsManager::class.java)
            .queryStatsForUid(app.getSystemService(StorageManager::class.java).getUuidForPath(app.filesDir), Process.myUid())
        return stats.appBytes + stats.dataBytes
    }

    suspend fun install(app: Context, code: String): Int {
        require(code in available)
        val version = changes[code]
        updates.lock()
        try {
            val now = System.currentTimeMillis()
            if (lastCatalog == null || now - catalogTime !in 0 until 3600000L) {
                lastCatalog = catalog(get("catalog.txt", 64_000))
                catalogTime = now
            }
            val e = requireNotNull(lastCatalog?.get(code))
            val dest = file(app, code)
            if (dest.length() == e.size.toLong() && runCatching { parse(dest.readBytes(), e) }.isSuccess) {
                dest.setLastModified(now)
                return e.count
            }
            val data = get(e.name, e.size)
            parse(data, e)
            val directory = dir(app).apply { mkdirs() }
            val cache = directory.listFiles().orEmpty().filter { it.extension == "pack" }
            val old = cache.filterNot { it == dest }.sortedBy { it.lastModified() }.iterator()
            var used = usage(app)
            var total = cache.sumOf { it.length() }
            // Only our re-downloadable cache may be evicted, never user dictionaries.
            if (!fits(used - total + dest.length(), dest.length(), e.size.toLong())) error("Лимит 170 МБ")
            val tmp = File(directory, "update.tmp")
            try {
                while (!fits(used, total, e.size.toLong())) {
                    check(old.hasNext()) { "Лимит 170 МБ" }
                    val victim = old.next()
                    val size = victim.length()
                    check(victim.delete())
                    used -= size
                    total -= size
                }
                tmp.writeBytes(data)
                synchronized(changes) {
                    check(changes[code] == version && tmp.renameTo(dest))
                }
            } finally {
                tmp.delete()
            }
            return e.count
        } finally {
            updates.unlock()
        }
    }

    fun delete(app: Context, code: String) {
        if (code in available) synchronized(changes) {
            changes[code] = (changes[code] ?: 0L) + 1L
            file(app, code).delete()
        }
    }
}
