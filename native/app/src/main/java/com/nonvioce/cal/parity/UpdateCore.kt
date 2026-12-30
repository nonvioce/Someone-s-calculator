package com.nonvioce.cal.parity

import org.json.JSONArray
import org.json.JSONObject

/**
 * 更新检查的纯逻辑（批次 6），对照 Dart `lib/update_check.dart` +
 * `lib/update_check_core.dart`。
 *
 * 只做「HTTP 响应 → 四态结果」和 SemVer 比较，不联网；联网在
 * `com.nonvioce.cal.UpdateClient`，且**只在用户点「检查更新」时调用**：
 * 不在启动、不在后台、不做定时检查。
 *
 * 四态与 Dart 一致：
 *  · [UpdateStatus.AVAILABLE]  有比当前版本新的 release；
 *  · [UpdateStatus.UP_TO_DATE] 最新候选不比当前新；
 *  · [UpdateStatus.NO_RELEASE] 仓库没有可用 release（404 / 空列表 / 全是 draft）；
 *  · [UpdateStatus.FAILED]     网络/解析失败，或 GitHub 返回非 200（含 403/429 限流）。
 */
object UpdateCore {

    const val REPO = "nonvioce/Someone-s-calculator"
    const val RELEASES_URI = "https://api.github.com/repos/$REPO/releases"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"

    const val MESSAGE_NO_RELEASE = "仓库还没有发布任何版本"
    const val FALLBACK_APP_VERSION = "1.0.0"

    enum class UpdateStatus { NO_RELEASE, UP_TO_DATE, AVAILABLE, FAILED }

    data class UpdateResult(
        val status: UpdateStatus,
        val message: String,
        val currentVersion: String,
        val latestVersion: String? = null,
        val notes: String? = null,
        /** APK 直链；没有 APK 资源时退化成 release 页面。 */
        val downloadUrl: String? = null,
        val pageUrl: String? = null,
    ) {
        val hasDownload: Boolean
            get() = !downloadUrl.isNullOrEmpty()
    }

    /**
     * 把 GitHub releases 的 HTTP 响应转成结果。任何 JSON 异常都在内部兜住，
     * 绝不把异常抛到界面（否则「正在连接…」会一直转）。
     */
    fun parseResponse(httpStatus: Int, body: String, currentVersion: String): UpdateResult {
        if (httpStatus == 404) {
            return UpdateResult(UpdateStatus.NO_RELEASE, MESSAGE_NO_RELEASE, currentVersion)
        }
        if (httpStatus != 200) {
            val suffix = if (httpStatus == 403 || httpStatus == 429) {
                "（请求被限流，请稍后再试）"
            } else {
                ""
            }
            return UpdateResult(
                UpdateStatus.FAILED,
                "GitHub 返回 HTTP $httpStatus$suffix",
                currentVersion,
            )
        }

        return try {
            val decoded = try {
                JSONArray(body)
            } catch (e: Exception) {
                // Dart 侧 200 但顶层是任意合法非数组 JSON（对象 / null / 数字 / 布尔 / 字符串）
                // 时按 NO_RELEASE 处理；非法 JSON 仍是 FAILED。
                if (isValidNonArrayJson(body)) {
                    return UpdateResult(
                        UpdateStatus.NO_RELEASE,
                        MESSAGE_NO_RELEASE,
                        currentVersion,
                    )
                }
                throw e
            }
            if (decoded.length() == 0) {
                return UpdateResult(
                    UpdateStatus.NO_RELEASE,
                    MESSAGE_NO_RELEASE,
                    currentVersion,
                )
            }
            val release = latestRelease(decoded)
                ?: return UpdateResult(
                    UpdateStatus.NO_RELEASE,
                    MESSAGE_NO_RELEASE,
                    currentVersion,
                )

            val tag = release.optStringValue("tag_name") ?: ""
            val page = release.optStringValue("html_url") ?: ""
            val notes = release.optStringValue("body")?.trim()?.ifEmpty { null }

            var apk: String? = null
            val assets = release.optJSONArray("assets") ?: JSONArray()
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = (asset.optStringValue("name") ?: "").lowercase()
                if (name.endsWith(".apk")) {
                    val url = asset.optStringValue("browser_download_url") ?: ""
                    if (url.isNotEmpty()) apk = url
                    // 与 Dart 一致：只认第一个 .apk 资源，即使它没有下载地址。
                    break
                }
            }
            val download = apk ?: page.ifEmpty { RELEASES_PAGE }

            return if (compareVersions(tag, currentVersion) <= 0) {
                UpdateResult(
                    UpdateStatus.UP_TO_DATE,
                    "已是最新版本 $currentVersion",
                    currentVersion,
                    latestVersion = tag,
                )
            } else {
                UpdateResult(
                    UpdateStatus.AVAILABLE,
                    "发现新版本 $tag（当前 $currentVersion）",
                    currentVersion,
                    latestVersion = tag,
                    notes = notes,
                    downloadUrl = download,
                    pageUrl = page.ifEmpty { RELEASES_PAGE },
                )
            }
        } catch (e: Exception) {
            UpdateResult(
                UpdateStatus.FAILED,
                "版本信息解析失败：${brief(e)}",
                currentVersion,
            )
        }
    }

    /** 网络异常/超时：与 Dart 的「检查失败：…」同口径，绝不外抛。 */
    fun networkFailure(currentVersion: String, error: Throwable): UpdateResult =
        UpdateResult(
            UpdateStatus.FAILED,
            "检查失败：${brief(error)}",
            currentVersion,
        )

    /** 未 draft 的 release 里取版本号最大的；没有可用 release 返回 null。 */
    fun latestRelease(releases: JSONArray): JSONObject? {
        var best: JSONObject? = null
        var bestTag = ""
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft", false)) continue
            val tag = release.optStringValue("tag_name") ?: ""
            if (best == null || compareVersions(tag, bestTag) > 0) {
                best = release
                bestTag = tag
            }
        }
        return best
    }

    /**
     * SemVer 2.0.0 优先级比较，返回 -1 / 0 / 1。
     * 规则与 Dart `lib/update_check_core.dart` 逐条一致；golden `update` 段重放。
     */
    fun compareVersions(a: String, b: String): Int {
        val va = parseVersion(a)
        val vb = parseVersion(b)

        val n = maxOf(va.core.size, vb.core.size)
        for (i in 0 until n) {
            val x = va.core.getOrElse(i) { 0L }
            val y = vb.core.getOrElse(i) { 0L }
            if (x != y) return x.compareTo(y)
        }

        val pa = va.pre
        val pb = vb.pre
        if (pa == null && pb == null) return 0
        if (pa == null) return 1
        if (pb == null) return -1

        val m = minOf(pa.size, pb.size)
        for (i in 0 until m) {
            val cmp = compareIdentifier(pa[i], pb[i])
            if (cmp != 0) return cmp
        }
        return pa.size.compareTo(pb.size)
    }

    private data class ParsedVersion(val core: List<Long>, val pre: List<String>?)

    private fun parseVersion(raw: String): ParsedVersion {
        var s = raw.trim()
        if (s.isNotEmpty() && (s[0] == 'v' || s[0] == 'V')) {
            s = s.substring(1)
        }
        // 批次 94：debug 变体的构建后缀不参与版本比较，否则同号 release 会被判为「发现新版本」。
        if (s.endsWith("-debug")) s = s.removeSuffix("-debug")
        val plus = s.indexOf('+')
        if (plus >= 0) s = s.substring(0, plus)
        var pre: List<String>? = null
        val dash = s.indexOf('-')
        if (dash >= 0) {
            val tail = s.substring(dash + 1).trim()
            if (tail.isNotEmpty()) pre = tail.split('.').map { it.trim() }
            s = s.substring(0, dash)
        }
        val core = s.split('.').map { it.trim().toLongOrNull() ?: 0L }
        return ParsedVersion(core, pre)
    }

    private val digits = Regex("^\\d+$")

    private fun compareIdentifier(a: String, b: String): Int {
        val aNumeric = digits.matches(a)
        val bNumeric = digits.matches(b)
        if (aNumeric && bNumeric) return compareNumeric(a, b)
        if (aNumeric) return -1
        if (bNumeric) return 1
        return compareStrings(a, b)
    }

    /** 仅含数字的段按数值比，允许超过 Int 范围（按十进制串比）。 */
    private fun compareNumeric(a: String, b: String): Int {
        val x = stripLeadingZeros(a)
        val y = stripLeadingZeros(b)
        if (x.length != y.length) return x.length.compareTo(y.length)
        return compareStrings(x, y)
    }

    /**
     * 字符串按字典序比较并归一化成 -1 / 0 / 1。
     * Kotlin 的 `String.compareTo` 返回码点差值（如 -16），不能直接当三值比较结果；
     * Dart `String.compareTo` 与 golden 口径都是 -1 / 0 / 1。
     */
    private fun compareStrings(a: String, b: String): Int = when {
        a < b -> -1
        a > b -> 1
        else -> 0
    }

    private fun stripLeadingZeros(s: String): String {
        var i = 0
        while (i < s.length - 1 && s[i] == '0') i++
        return s.substring(i)
    }

    /**
     * 读取字符串字段，把「键不存在」和「键存在但值为 JSON null」都映射为 null。
     * Android libcore 的 `optString(key, fallback)` 对 JSON null 会返回字面量 "null"，
     * Dart 侧 `r['body'] as String?` 返回 null；这里显式判 isNull 保持两端一致。
     */
    private fun JSONObject.optStringValue(key: String): String? {
        if (isNull(key)) return null
        // Dart 侧 tag_name/html_url/name/browser_download_url 用字符串插值，
        // 数字/布尔也会转成字符串；不能像旧实现那样映射成空串。
        return opt(key)?.toString()
    }

    /** 顶层是否为合法 JSON 值（且不是数组 —— 数组解析失败时调用方已排除）。 */
    private fun isValidNonArrayJson(body: String): Boolean {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed == "null" || trimmed == "true" || trimmed == "false") return true
        if (jsonNumber.matches(trimmed)) return true
        if (trimmed.startsWith("\"")) {
            return runCatching { JSONObject("{\"v\":$trimmed}") }.isSuccess
        }
        if (trimmed.startsWith("{")) {
            return runCatching { JSONObject(trimmed) }.isSuccess
        }
        return false
    }

    private val jsonNumber = Regex("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?")

    private fun brief(e: Throwable): String {
        val s = e.toString().replace(Regex("\\s+"), " ")
        return if (s.length > 72) "${s.substring(0, 72)}…" else s
    }
}
