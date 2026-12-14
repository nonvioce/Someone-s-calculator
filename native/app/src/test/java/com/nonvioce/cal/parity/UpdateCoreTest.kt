package com.nonvioce.cal.parity

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.SocketTimeoutException

/**
 * 批次 6：更新检查纯逻辑 Dart / Kotlin 一致性。
 *
 * · golden `update.compareVersions` 由 Dart `lib/update_check_core.dart` 现场生成，
 *   用例逐条搬自 `test/update_check_test.dart`「版本号比较」分组，这里逐条重放；
 * · 四态、限流、候选选择与解析失败用例同样搬自 Dart 测试（网络层注入假的，
 *   本测试完全不联网）。
 *
 * 「仅手动触发」是结构性约束：UpdateCore 只做纯解析，没有任何定时器/启动钩子；
 * 唯一联网入口 UpdateClient.fetchReleases() 只由 SettingsActivity 的「检查」按钮调用。
 */
class UpdateCoreTest {

    private lateinit var update: JSONObject

    @Before
    fun loadGolden() {
        val path = System.getProperty("parity.golden")
            ?: error("缺少 -Dparity.golden；CI 里由 native-ci.yml 传入")
        val file = File(path)
        assertTrue(
            "golden 文件不存在：$path（先在 parity/ 下执行 dart run bin/generate_golden.dart）",
            file.isFile,
        )
        update = JSONObject(file.readText(Charsets.UTF_8)).getJSONObject("update")
    }

    // ------------------------------------------------------------------ golden

    @Test
    fun compareVersionsMatchesDart() {
        val cases = update.getJSONArray("compareVersions")
        assertTrue(
            "compareVersions 至少要有 update_check_test.dart 的 19 条用例，现在 ${cases.length()}",
            cases.length() >= 19,
        )
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val actual = UpdateCore.compareVersions(c.getString("a"), c.getString("b"))
            assertEquals(
                "update/compareVersions[$i] '${c.getString("a")}' vs '${c.getString("b")}'",
                c.getInt("result"),
                actual,
            )
        }
    }

    @Test
    fun releasesAddressesMatchDartAndTask() {
        assertEquals(
            update.getString("releasesUri"),
            UpdateCore.RELEASES_URI,
        )
        assertEquals(
            "https://api.github.com/repos/nonvioce/Someone-s-calculator/releases",
            UpdateCore.RELEASES_URI,
        )
        assertEquals(
            update.getString("releasesPage"),
            UpdateCore.RELEASES_PAGE,
        )
    }

    // ------------------------------------------------------------------ 四态

    @Test
    fun emptyListMeansNoRelease() {
        val r = UpdateCore.parseResponse(200, "[]", "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.NO_RELEASE, r.status)
        assertTrue(r.message.contains("还没有发布"))
        assertFalse(r.hasDownload)
        assertEquals("1.0.0", r.currentVersion)
    }

    @Test
    fun notFoundMeansNoRelease() {
        val r = UpdateCore.parseResponse(404, "{\"message\":\"Not Found\"}", "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.NO_RELEASE, r.status)
    }

    @Test
    fun availableWithApkAsset() {
        val body = """
            [{"tag_name":"v1.2.0","html_url":"https://github.com/nonvioce/Someone-s-calculator/releases/tag/v1.2.0",
              "body":"修复了指数间距","assets":[
                {"name":"app-arm64-v8a-release.apk","browser_download_url":"https://example.com/app.apk"}
              ]}]
        """.trimIndent()
        val r = UpdateCore.parseResponse(200, body, "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.AVAILABLE, r.status)
        assertEquals("v1.2.0", r.latestVersion)
        assertEquals("https://example.com/app.apk", r.downloadUrl)
        assertEquals("修复了指数间距", r.notes)
        assertTrue(r.hasDownload)
    }

    @Test
    fun noApkFallsBackToReleasePage() {
        val body = """
            [{"tag_name":"2.0.0","html_url":"https://github.com/nonvioce/Someone-s-calculator/releases/tag/2.0.0","assets":[]}]
        """.trimIndent()
        val r = UpdateCore.parseResponse(200, body, "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.AVAILABLE, r.status)
        assertTrue(r.downloadUrl.orEmpty().contains("/releases/tag/2.0.0"))
    }

    @Test
    fun notNewerMeansUpToDate() {
        val r = UpdateCore.parseResponse(
            200,
            "[{\"tag_name\":\"v1.0.0\",\"assets\":[]}]",
            "1.0.0",
        )
        assertEquals(UpdateCore.UpdateStatus.UP_TO_DATE, r.status)
        assertFalse(r.hasDownload)
        assertTrue(r.message.contains("已是最新版本"))
    }

    // ------------------------------------------------------------------ 异常 / 限流

    @Test
    fun http500Fails() {
        val r = UpdateCore.parseResponse(500, "oops", "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.FAILED, r.status)
        assertTrue(r.message.contains("500"))
    }

    @Test
    fun rateLimit403And429HaveExplicitMessage() {
        for (status in intArrayOf(403, 429)) {
            val r = UpdateCore.parseResponse(status, "{\"message\":\"rate limit\"}", "1.0.0")
            assertEquals(UpdateCore.UpdateStatus.FAILED, r.status)
            assertTrue("HTTP $status 文案要带状态码", r.message.contains("$status"))
            assertTrue("HTTP $status 文案要明确说明限流", r.message.contains("限流"))
        }
    }

    @Test
    fun invalidJsonFailsWithoutThrowing() {
        val r = UpdateCore.parseResponse(200, "<html>", "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.FAILED, r.status)
        assertTrue(r.message.contains("解析失败"))
    }

    @Test
    fun topLevelNonArrayJsonMeansNoRelease() {
        // 与 Dart `if (decoded is! List || decoded.isEmpty) return noRelease` 对齐：
        // 对象、null、数字、布尔、字符串都算合法 JSON，但都不是 release 数组。
        for (body in listOf("{}", "null", "123", "true", "\"text\"")) {
            val r = UpdateCore.parseResponse(200, body, "1.0.0")
            assertEquals("body=$body", UpdateCore.UpdateStatus.NO_RELEASE, r.status)
            assertTrue("body=$body", r.message.contains("还没有发布"))
        }
        // 尾部有垃圾仍不是合法 JSON。
        val bad = UpdateCore.parseResponse(200, "null extra", "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.FAILED, bad.status)
    }

    @Test
    fun nonStringInterpolatedFieldsAreNotDropped() {
        // Dart 对这些字段用字符串插值；数字/布尔应转字符串，而不是变空串。
        val body = """
            [{"tag_name":123,"html_url":true,
              "assets":[{"name":"app.apk","browser_download_url":789}]}]
        """.trimIndent()
        val r = UpdateCore.parseResponse(200, body, "0.0.1")
        assertEquals(UpdateCore.UpdateStatus.AVAILABLE, r.status)
        assertEquals("123", r.latestVersion)
        assertEquals("true", r.pageUrl)
        assertEquals("789", r.downloadUrl)
    }

    @Test
    fun networkTimeoutFailsWithoutThrowing() {
        val r = UpdateCore.networkFailure(
            "1.0.0",
            SocketTimeoutException("Read timed out"),
        )
        assertEquals(UpdateCore.UpdateStatus.FAILED, r.status)
        assertTrue(r.message.contains("检查失败"))
        assertTrue(r.message.contains("SocketTimeoutException"))
        assertEquals("1.0.0", r.currentVersion)
    }

    // ------------------------------------------------------------------ 候选选择

    @Test
    fun picksHighestVersionNotFirst() {
        val body = """
            [{"tag_name":"v1.1.0","html_url":"https://example.com/old","assets":[]},
             {"tag_name":"v1.2.0-beta.5","html_url":"https://example.com/b5","assets":[]},
             {"tag_name":"v1.2.0-beta.4","html_url":"https://example.com/b4","assets":[]}]
        """.trimIndent()
        val r = UpdateCore.parseResponse(200, body, "1.2.0-beta.4")
        assertEquals(UpdateCore.UpdateStatus.AVAILABLE, r.status)
        assertEquals("v1.2.0-beta.5", r.latestVersion)
        assertEquals("https://example.com/b5", r.downloadUrl)
    }

    @Test
    fun draftReleasesAreSkipped() {
        val body = """
            [{"tag_name":"v2.0.0","draft":true,"assets":[]},
             {"tag_name":"v1.1.0","draft":false,"assets":[]}]
        """.trimIndent()
        val r = UpdateCore.parseResponse(200, body, "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.AVAILABLE, r.status)
        assertEquals("v1.1.0", r.latestVersion)
    }

    @Test
    fun allDraftsMeansNoRelease() {
        val body = "[{\"tag_name\":\"v2.0.0\",\"draft\":true,\"assets\":[]}]"
        val r = UpdateCore.parseResponse(200, body, "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.NO_RELEASE, r.status)
    }

    @Test
    fun prereleaseDoesNotUpgradeStable() {
        val r = UpdateCore.parseResponse(
            200,
            "[{\"tag_name\":\"v1.2.0-beta.5\",\"assets\":[]}]",
            "1.2.0",
        )
        assertEquals(UpdateCore.UpdateStatus.UP_TO_DATE, r.status)
        assertFalse(r.hasDownload)
    }

    @Test
    fun jsonNullFieldsAreNotStringNull() {
        val body = """
            [{"tag_name":"v1.2.0","html_url":null,"body":null,
              "assets":[{"name":"app.apk","browser_download_url":null}]}]
        """.trimIndent()
        val r = UpdateCore.parseResponse(200, body, "1.0.0")
        assertEquals(UpdateCore.UpdateStatus.AVAILABLE, r.status)
        assertEquals("v1.2.0", r.latestVersion)
        assertEquals(null, r.notes)
        assertEquals(UpdateCore.RELEASES_PAGE, r.pageUrl)
        assertTrue("null 下载地址不能变成字符串 null", r.downloadUrl != "null")
    }

    @Test
    fun coreSegmentsUse64BitRange() {
        assertTrue(UpdateCore.compareVersions("1.0.3000000000", "1.0.1") > 0)
    }
}
