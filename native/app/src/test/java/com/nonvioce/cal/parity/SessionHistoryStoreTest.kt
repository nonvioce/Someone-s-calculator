package com.nonvioce.cal.parity

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 批次 5：历史存档接线断言。
 *
 * 复现 Dart 侧 `session.json` 口径：
 *  · 写入 → 读回；
 *  · 跨进程模拟（新建 SessionStore 实例读同一目录）；
 *  · 损坏文件 / 版本不符兜底为空历史；
 *  · 超过 200 条从最旧开始淘汰（内存与落盘、重启恢复都一致）；
 *  · 只落盘有结果的条目（失败条目在内存但不进 JSON）。
 */
class SessionHistoryStoreTest {

    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("cal-history-test").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun store(): SessionHistoryStore =
        SessionHistoryStore(SessionStore(dir, "session.json"))

    @Test
    fun writeThenReadBackAcrossFreshInstance() {
        val first = store()
        first.record("1+1", "2", 12)
        first.record("Integrate[x^2, x]", "x^3/3", 34)
        first.save()

        // 模拟跨进程：全新实例读同一目录。
        val second = store()
        val loaded = second.load()
        assertEquals(2, loaded.size)
        assertEquals("1+1", loaded[0].input)
        assertEquals("2", loaded[0].text)
        assertEquals(12L, loaded[0].ms)
        assertEquals("Integrate[x^2, x]", loaded[1].input)
        assertEquals("x^3/3", loaded[1].text)
        assertEquals(34L, loaded[1].ms)
        assertTrue(loaded.all { it.ok })
    }

    @Test
    fun onlySuccessfulEntriesArePersisted() {
        val store = store()
        store.record("1+1", "2", 1)
        store.record("bad[[", null, 2) // 失败条目留在内存历史，但不落盘
        store.record("Sin[0]", "0", 3)
        assertEquals(3, store.history().size)
        store.save()

        val reloaded = store()
        val loaded = reloaded.load()
        assertEquals(2, loaded.size)
        assertEquals(listOf("1+1", "Sin[0]"), loaded.map { it.input })

        val raw = JSONObject(File(dir, "session.json").readText(Charsets.UTF_8))
        assertEquals(1, raw.getInt("version"))
        val history = raw.getJSONArray("history")
        assertEquals(2, history.length())
        val entry = history.getJSONObject(0)
        assertEquals(setOf("input", "text", "ms"), entry.keys().asSequence().toSet())
        assertTrue(raw.has("defs"))
        assertEquals(0, raw.getJSONArray("defs").length())
    }

    @Test
    fun corruptedFileFallsBackToEmptyAndCanBeOverwritten() {
        val file = File(dir, "session.json")
        file.writeText("{ not valid json !!!")

        val store = store()
        assertTrue("损坏文件应兜底为空历史", store.load().isEmpty())
        assertTrue(store.history().isEmpty())

        // 损坏后仍能正常写入并恢复，不留坏存档。
        store.record("2+2", "4", 5)
        store.save()
        val reloaded = store()
        assertEquals(1, reloaded.load().size)
        assertEquals("4", reloaded.load()[0].text)
    }

    @Test
    fun versionMismatchFallsBackToEmpty() {
        File(dir, "session.json").writeText(
            """{"version":99,"defs":[],"history":[{"input":"1","text":"1","ms":0}]}""",
        )
        assertTrue(store().load().isEmpty())
    }

    @Test
    fun overLimitEvictsOldestInMemoryAndOnDisk() {
        val store = store()
        for (i in 0 until 205) {
            store.record("expr$i", "res$i", i.toLong())
        }
        val mem = store.history()
        assertEquals(200, mem.size)
        assertEquals("expr5", mem.first().input)
        assertEquals("expr204", mem.last().input)

        store.save()
        val reloaded = store()
        val loaded = reloaded.load()
        assertEquals(200, loaded.size)
        assertEquals("expr5", loaded.first().input)
        assertEquals("res5", loaded.first().text)
        assertEquals("expr204", loaded.last().input)
        assertEquals("res204", loaded.last().text)
        assertTrue(loaded.none { it.input == "expr0" })
    }

    @Test
    fun restoringOversizedHistoryTrimsToLast200() {
        val payload = JSONObject()
        payload.put("defs", JSONArray())
        val history = JSONArray()
        for (i in 0 until 230) {
            history.put(
                JSONObject().put("input", "e$i").put("text", "r$i").put("ms", i.toLong()),
            )
        }
        payload.put("history", history)
        SessionStore(dir, "session.json").save(payload)

        val loaded = store().load()
        assertEquals(200, loaded.size)
        assertEquals("e30", loaded.first().input)
        assertEquals("e229", loaded.last().input)
    }

    @Test
    fun clearHistoryPersistsEmptyList() {
        val store = store()
        store.record("a=1", "1", 1)
        store.save()
        store.clearHistory()
        store.save()
        assertTrue(store.history().isEmpty())
        assertTrue(store().load().isEmpty())
    }

    @Test
    fun malformedHistoryEntriesAreSkipped() {
        val payload = JSONObject()
        payload.put("defs", JSONArray())
        payload.put(
            "history",
            JSONArray()
                .put(JSONObject().put("input", "ok").put("text", "1").put("ms", 2))
                .put("not-an-object")
                .put(JSONObject().put("input", "no-text"))
                .put(JSONObject().put("input", "").put("text", "x")),
        )
        SessionStore(dir, "session.json").save(payload)
        val loaded = store().load()
        assertEquals(1, loaded.size)
        assertEquals("ok", loaded[0].input)
        assertNull(loaded[0].let { if (it.ok) null else "failed" })
    }
}
