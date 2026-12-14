package com.nonvioce.cal.parity

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * `test/session_store_test.dart` 的 Kotlin 侧断言：
 * 原子写、临时文件不残留、串行保存、损坏文件兜底、版本不符兜底。
 */
class SessionStoreTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("cal-store-test").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun singleSaveRoundTrips() {
        val store = SessionStore(dir, "session.json")
        store.save(JSONObject(mapOf("hello" to "world")))
        val data = store.load()
        assertNotNull(data)
        assertEquals("world", data!!.getString("hello"))
        assertEquals(1, data.getInt("version"))
    }

    @Test
    fun missingFileReturnsNull() {
        assertNull(SessionStore(dir, "nope.json").load())
    }

    @Test
    fun corruptedFileFallsBackToNull() {
        File(dir, "session.json").writeText("{ this is not json")
        assertNull(SessionStore(dir, "session.json").load())
    }

    @Test
    fun versionMismatchFallsBackToNull() {
        File(dir, "session.json").writeText("""{"version":99,"n":1}""")
        assertNull(SessionStore(dir, "session.json").load())
    }

    @Test
    fun laterSaveWins() {
        val store = SessionStore(dir, "session.json")
        store.save(JSONObject(mapOf("n" to 1)))
        store.save(JSONObject(mapOf("n" to 2)))
        store.save(JSONObject(mapOf("n" to 3)))
        assertEquals(3, store.load()!!.getInt("n"))
    }

    @Test
    fun noTemporaryFilesRemain() {
        val store = SessionStore(dir, "session.json")
        repeat(5) { store.save(JSONObject(mapOf("n" to it))) }
        val names = dir.listFiles().orEmpty().map { it.name }
        assertTrue(
            "不应残留临时文件：$names",
            names.none { it.endsWith(".tmp") },
        )
        assertTrue(names.contains("session.json"))
    }

    @Test
    fun concurrentSavesStayValidAndOrderedPerCall() {
        val store = SessionStore(dir, "session.json")
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val done = CountDownLatch(8)
        repeat(8) { i ->
            pool.execute {
                start.await()
                store.save(JSONObject(mapOf("n" to i)))
                done.countDown()
            }
        }
        start.countDown()
        assertTrue("并发保存超时", done.await(10, TimeUnit.SECONDS))
        pool.shutdownNow()

        val data = store.load()
        assertNotNull("并发保存不该写坏存档", data)
        val n = data!!.getInt("n")
        assertTrue("n 应是某次调用的值：$n", n in 0..7)
        val names = dir.listFiles().orEmpty().map { it.name }
        assertTrue("并发后不应残留临时文件：$names", names.none { it.endsWith(".tmp") })
    }
}
