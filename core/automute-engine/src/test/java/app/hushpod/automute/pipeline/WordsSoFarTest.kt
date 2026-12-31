package app.hushpod.automute.pipeline

import app.hushpod.automute.engine.Word
import app.hushpod.automute.storage.AutoMuteDao
import app.hushpod.automute.storage.EpisodeChunkCheckpointEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.lang.reflect.Proxy

class WordsSoFarTest {
    private val saved = sortedMapOf<Int, EpisodeChunkCheckpointEntity>()
    private val askedFrom = mutableListOf<Int>()

    /** Only answers the one query [WordsSoFar] uses. */
    private val dao = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AutoMuteDao::class.java)) { _, method, args ->
        check(method.name == "getCheckpointsFrom") { method.name }
        val from = args[1] as Int
        askedFrom += from
        saved.values.filter { it.chunkIndex >= from }.take(args[2] as Int)
    } as AutoMuteDao

    private fun save(index: Int) {
        val words = listOf(Word(1.0, 1.4, " word$index."))
        saved[index] = EpisodeChunkCheckpointEntity("key", index, index * 30.0, Json.encodeToString(words), "[]")
    }

    @Test
    fun `reads what is there and then only what is new`() = runBlocking {
        val soFar = WordsSoFar(dao, "file")
        assertNull(soFar.read())
        repeat(40) { save(it) }
        assertEquals(40, soFar.read()!!.words.size)
        save(40)
        askedFrom.clear()
        val words = soFar.read()!!.words
        assertEquals(listOf(40), askedFrom)
        assertEquals((0..40).map { "word$it." }, words.map { it.text.trim() })
        assertEquals(40 * 30.0 + 1.0, words.last().start, 0.01)
    }

    @Test
    fun `stops at a gap`() = runBlocking {
        listOf(0, 1, 3).forEach(::save)
        val soFar = WordsSoFar(dao, "file")
        assertEquals(2, soFar.read()!!.words.size)
        save(2)
        assertEquals(4, soFar.read()!!.words.size)
    }
}
