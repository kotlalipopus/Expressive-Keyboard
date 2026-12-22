package com.expressive.keyboard

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

internal fun testModel(code: String, triples: Boolean = false): BigramModel? {
    val suffix = if (triples) "_tri" else "_bi"
    val f = File("src/main/assets/dict/${code}${suffix}.txt")
    if (!f.exists()) return null
    return f.inputStream().channel.use { channel ->
        BigramModel(channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()), triples)
    }
}

class BigramModelTest {
    @Test fun allBundledRowsMatchText() {
        for (f in File("src/main/assets/dict").listFiles()!!) {
            val triples = f.name.endsWith("_tri.txt")
            if (!triples && !f.name.endsWith("_bi.txt")) continue
            val model = testModel(f.name.substringBeforeLast('_'), triples)!!
            var previous = ""
            f.forEachLine { line ->
                val key = line.substringBefore(' ', "").let { first ->
                    if (triples) first + " " + line.substringAfter(' ').substringBefore(' ') else first
                }
                check(key > previous) { "Unsorted or duplicate key in $f: $key" }
                previous = key
                val query = key.replace(' ', '|')
                val entries = line.substring(key.length + 1).split(' ')
                assertEquals(query, entries.map { it.substringBeforeLast('/') }, model.next(query))
                for (entry in entries) {
                    val cost = entry.substringAfterLast('/').toInt() / 2f
                    assertEquals(query, cost, model.cost(query, entry.substringBeforeLast('/')), 0f)
                }
            }
        }
    }

    @Test fun exactBoundariesAndMisses() {
        val bytes = "a hello/3 there/7\r\naa go/4\r\nя ты/1".toByteArray()
        val model = BigramModel(ByteBuffer.wrap(bytes))
        assertEquals(listOf("hello", "there"), model.next("a"))
        assertEquals(2f, model.cost("aa", "go"), 0f)
        assertEquals(listOf("ты"), model.next("я"))
        for (key in listOf("", "0", "a ", "ab", "aaa", "ю", "ё", "яя")) {
            assertFalse(model.known(key))
            assertEquals(-1f, model.cost(key, "go"), 0f)
        }
        assertEquals(-1f, model.cost("a", "missing"), 0f)
        assertFalse(BigramModel(ByteBuffer.allocate(0)).known("x"))
    }
}
