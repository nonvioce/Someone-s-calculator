package com.nonvioce.cal.plugin

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** 官方/自定义插件索引中的条目。 */
data class RegistryPlugin(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val minAppVersion: String,
    val sha256: String?,
    val url: String,
    val sizeBytes: Long?,
)

/** 插件索引解析或网络读取失败。 */
class PluginRegistryException(message: String) : Exception(message)

/**
 * GitHub 官方插件库索引（`index.json`）。
 *
 * 格式：
 * `{"plugins":[{"id","name","version","description","minAppVersion","sha256","url"}]}`；
 * 可选扩展字段 `sizeBytes` 用于在安装前展示大小。
 *
 * 索引 `plugins/index.json` 与 Release zip 由 `.github/workflows/plugin-release.yml`
 * 在推送 `plugin-math-tools-v*` tag 时生成并发布。
 */
object PluginRegistry {
    // 插件索引与 Release zip 后续统一放主仓库：plugins/index.json + 主仓库 Releases。
    const val DEFAULT_REGISTRY_URL =
        "https://raw.githubusercontent.com/nonvioce/Someone-s-calculator/main/plugins/index.json"

    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_BODY_BYTES = 1024 * 1024
    private val SHA256_PATTERN = Regex("^[0-9a-fA-F]{64}$")

    fun parse(json: String): List<RegistryPlugin> {
        val root = try {
            JSONObject(json)
        } catch (t: Exception) {
            throw PluginRegistryException("插件库索引不是合法 JSON")
        }
        if (!root.has("plugins") || root.isNull("plugins")) {
            throw PluginRegistryException("插件库索引缺少 plugins 字段")
        }
        val arr = root.optJSONArray("plugins")
            ?: throw PluginRegistryException("插件库索引 plugins 必须是数组")
        val result = mutableListOf<RegistryPlugin>()
        val seen = mutableSetOf<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i)
                ?: throw PluginRegistryException("插件库第 ${i + 1} 项不是对象")
            val id = requiredString(obj, "id", i)
            if (!PluginManifest.isValidId(id)) {
                throw PluginRegistryException("插件库第 ${i + 1} 项 id 非法：$id")
            }
            if (!seen.add(id)) {
                throw PluginRegistryException("插件库存在重复 id：$id")
            }
            val name = requiredString(obj, "name", i)
            val version = requiredString(obj, "version", i)
            val url = requiredString(obj, "url", i)
            if (!url.startsWith("https://") && !url.startsWith("http://")) {
                throw PluginRegistryException("插件库第 ${i + 1} 项 url 非法：$url")
            }
            val description = optionalString(obj, "description")
            val minAppVersion = optionalString(obj, "minAppVersion")
            val sha256 = optionalString(obj, "sha256").takeIf { it.isNotEmpty() }
            if (sha256 != null && !SHA256_PATTERN.matches(sha256)) {
                throw PluginRegistryException("插件库第 ${i + 1} 项 sha256 非法")
            }
            val sizeBytes = when {
                obj.has("sizeBytes") && !obj.isNull("sizeBytes") -> {
                    val raw = obj.opt("sizeBytes")
                    val value = when (raw) {
                        is Number -> raw.toLong()
                        is String -> raw.trim().toLongOrNull()
                        else -> null
                    }
                    if (value == null || value < 0) {
                        throw PluginRegistryException("插件库第 ${i + 1} 项 sizeBytes 非法")
                    }
                    value
                }
                else -> null
            }
            result.add(
                RegistryPlugin(
                    id = id,
                    name = name,
                    version = version,
                    description = description,
                    minAppVersion = minAppVersion,
                    sha256 = sha256?.lowercase(),
                    url = url,
                    sizeBytes = sizeBytes,
                ),
            )
        }
        return result
    }

    private fun requiredString(obj: JSONObject, key: String, index: Int): String {
        if (!obj.has(key) || obj.isNull(key)) {
            throw PluginRegistryException("插件库第 ${index + 1} 项缺少字段：$key")
        }
        val value = when (val raw = obj.opt(key)) {
            is String -> raw.trim()
            is Number -> raw.toString()
            else -> throw PluginRegistryException("插件库第 ${index + 1} 项 $key 类型错误")
        }
        if (value.isEmpty()) {
            throw PluginRegistryException("插件库第 ${index + 1} 项 $key 为空")
        }
        return value
    }

    private fun optionalString(obj: JSONObject, key: String): String =
        if (obj.has(key) && !obj.isNull(key)) obj.optString(key, "").trim() else ""

    /** 后台线程拉取并解析索引；失败抛带可读信息的 [PluginRegistryException]。 */
    fun fetch(url: String = DEFAULT_REGISTRY_URL): List<RegistryPlugin> {
        val body = try {
            httpGet(url)
        } catch (e: PluginRegistryException) {
            throw e
        } catch (e: Exception) {
            throw PluginRegistryException("读取插件库失败：${e.message ?: e.javaClass.simpleName}")
        }
        return parse(body)
    }

    private fun httpGet(url: String): String {
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            throw PluginRegistryException("插件库地址非法：$url")
        }
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            throw PluginRegistryException("插件库地址非法：${e.message ?: url}")
        }
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "Someone-s-calculator")
            val status = connection.responseCode
            if (status !in 200..299) {
                throw PluginRegistryException("插件库请求失败：HTTP $status")
            }
            val deadline = System.nanoTime() + READ_TIMEOUT_MS * 1_000_000L
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            connection.inputStream.use { input ->
                while (true) {
                    if (System.nanoTime() > deadline) {
                        throw SocketTimeoutException("读取插件库响应超时")
                    }
                    val n = input.read(buf)
                    if (System.nanoTime() > deadline) {
                        throw SocketTimeoutException("读取插件库响应超时")
                    }
                    if (n < 0) break
                    if (out.size() + n > MAX_BODY_BYTES) {
                        throw PluginRegistryException("插件库索引过大（上限 $MAX_BODY_BYTES 字节）")
                    }
                    out.write(buf, 0, n)
                }
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        } catch (e: PluginRegistryException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw PluginRegistryException("读取插件库超时：${e.message ?: "网络超时"}")
        } catch (e: IOException) {
            throw PluginRegistryException("网络读取插件库失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            connection.disconnect()
        }
    }
}
