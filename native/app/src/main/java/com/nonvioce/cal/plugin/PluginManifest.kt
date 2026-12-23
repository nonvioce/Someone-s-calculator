package com.nonvioce.cal.plugin

import org.json.JSONObject
import java.io.File

/** 插件 manifest 校验失败。 */
class PluginException(message: String) : Exception(message)

/**
 * 插件包内 `manifest.json` 的解析结果。
 *
 * 必填字段：id / name / version / apiVersion / minAppVersion / entry；
 * 可选字段：description（默认空）、permissions（字符串数组，默认空）。
 */
data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val apiVersion: Int,
    val minAppVersion: String,
    val entry: String,
    val description: String,
    val permissions: List<String>,
) {
    companion object {
        private val ID_PATTERN = Regex("^[a-z0-9][a-z0-9._-]{0,63}$")
        private val ENTRY_PATTERN = Regex("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*$")

        fun isValidId(id: String): Boolean = ID_PATTERN.matches(id)

        fun parseFile(file: File): PluginManifest =
            parse(file.readText(Charsets.UTF_8))

        fun parse(json: String): PluginManifest {
            val obj = try {
                JSONObject(json)
            } catch (t: Exception) {
                throw PluginException("manifest.json 不是合法 JSON")
            }

            fun requiredString(key: String): String {
                if (!obj.has(key) || obj.isNull(key)) {
                    throw PluginException("manifest.json 缺少字段：$key")
                }
                val value = when (val raw = obj.opt(key)) {
                    is String -> raw.trim()
                    is Number -> raw.toString()
                    else -> throw PluginException("manifest.json 字段类型错误：$key")
                }
                if (value.isEmpty()) {
                    throw PluginException("manifest.json 字段为空：$key")
                }
                return value
            }

            val id = requiredString("id")
            if (!isValidId(id)) {
                throw PluginException("manifest.json id 非法：$id")
            }
            val name = requiredString("name")
            val version = requiredString("version")
            val minAppVersion = requiredString("minAppVersion")
            val entry = requiredString("entry")
            if (!ENTRY_PATTERN.matches(entry)) {
                throw PluginException("manifest.json entry 非法：$entry")
            }

            if (!obj.has("apiVersion") || obj.isNull("apiVersion")) {
                throw PluginException("manifest.json 缺少字段：apiVersion")
            }
            val apiVersion = when (val raw = obj.opt("apiVersion")) {
                is Number -> raw.toInt()
                is String -> raw.trim().toIntOrNull()
                    ?: throw PluginException("manifest.json apiVersion 非法：$raw")
                else -> throw PluginException("manifest.json apiVersion 非法")
            }
            if (apiVersion < 1) {
                throw PluginException("manifest.json apiVersion 非法：$apiVersion")
            }

            val description = if (obj.has("description") && !obj.isNull("description")) {
                obj.optString("description", "").trim()
            } else {
                ""
            }

            val permissions = mutableListOf<String>()
            if (obj.has("permissions") && !obj.isNull("permissions")) {
                val arr = obj.optJSONArray("permissions")
                    ?: throw PluginException("manifest.json permissions 必须是字符串数组")
                for (i in 0 until arr.length()) {
                    val item = arr.opt(i)
                    if (item !is String || item.trim().isEmpty()) {
                        throw PluginException("manifest.json permissions 含非法项")
                    }
                    permissions.add(item.trim())
                }
            }

            return PluginManifest(
                id = id,
                name = name,
                version = version,
                apiVersion = apiVersion,
                minAppVersion = minAppVersion,
                entry = entry,
                description = description,
                permissions = permissions,
            )
        }
    }
}
