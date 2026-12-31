package com.nonvioce.cal.plugin

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

/** 插件安装/校验/下载失败（消息可直接展示给用户）。 */
class PluginInstallException(message: String) : Exception(message)

/**
 * 插件包安装器（纯 JVM 逻辑，便于单测）：
 *  · zip 必须包含根目录 `manifest.json` 与 `classes.dex`；
 *  · 拒绝绝对路径、`..`、反斜杠、盘符等 zip 路径穿越；
 *  · registry 给了 sha256 时安装前校验整包；
 *  · 解压到 `pluginsDir/<id>/`，先解到临时目录再原子替换。
 */
object PluginInstaller {
    const val MANIFEST_NAME = "manifest.json"
    const val DEX_NAME = "classes.dex"

    private const val MAX_ENTRIES = 2048
    private const val MAX_MANIFEST_BYTES = 256 * 1024
    private const val MAX_UNCOMPRESSED_BYTES = 64L * 1024 * 1024
    private const val MAX_DOWNLOAD_BYTES = 32L * 1024 * 1024
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000

    fun sha256Hex(bytes: ByteArray): String =
        toHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return toHex(digest.digest())
    }

    private fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val value = b.toInt() and 0xff
            sb.append("0123456789abcdef"[value ushr 4])
            sb.append("0123456789abcdef"[value and 0x0f])
        }
        return sb.toString()
    }

    /** 校验并规范化 zip 条目路径；含穿越/非法路径直接拒绝。 */
    fun normalizeEntryName(name: String): String {
        if (name.isEmpty()) {
            throw PluginInstallException("插件包包含空路径条目")
        }
        if (name.startsWith("/") || name.contains('\\') || name.contains(':') || name.contains('\u0000')) {
            throw PluginInstallException("插件包包含非法路径：$name")
        }
        val trimmed = name.trimEnd('/')
        if (trimmed.isEmpty()) {
            throw PluginInstallException("插件包包含非法路径：$name")
        }
        val segments = trimmed.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) {
            throw PluginInstallException("插件包包含路径穿越：$name")
        }
        return name
    }

    /**
     * 从 zip 安装/更新插件到 [pluginsDir]/<id>/，返回 manifest。
     * [expectedSha256] 非空时校验整包 sha256，不区分大小写。
     */
    fun install(zipFile: File, pluginsDir: File, expectedSha256: String? = null): PluginManifest {
        if (!zipFile.isFile) {
            throw PluginInstallException("插件包不存在：${zipFile.name}")
        }
        if (!expectedSha256.isNullOrBlank()) {
            val actual = sha256Hex(zipFile)
            if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                throw PluginInstallException("插件包 sha256 校验失败")
            }
        }
        if (!pluginsDir.exists() && !pluginsDir.mkdirs()) {
            throw PluginInstallException("无法创建插件目录")
        }
        val staging = File(pluginsDir, ".staging-${System.nanoTime()}")
        try {
            ZipFile(zipFile).use { zf ->
                val entries = mutableListOf<Pair<java.util.zip.ZipEntry, String>>()
                val seen = mutableSetOf<String>()
                val iterator = zf.entries()
                while (iterator.hasMoreElements()) {
                    val entry = iterator.nextElement()
                    if (entries.size >= MAX_ENTRIES) {
                        throw PluginInstallException("插件包条目过多（上限 $MAX_ENTRIES）")
                    }
                    val safeName = normalizeEntryName(entry.name)
                    if (!seen.add(safeName)) {
                        throw PluginInstallException("插件包包含重复路径：$safeName")
                    }
                    entries.add(entry to safeName)
                }
                val names = seen
                if (MANIFEST_NAME !in names) {
                    throw PluginInstallException("插件包缺少 manifest.json")
                }
                if (DEX_NAME !in names) {
                    throw PluginInstallException("插件包缺少 classes.dex")
                }
                val manifestEntry = zf.getEntry(MANIFEST_NAME)
                    ?: throw PluginInstallException("插件包缺少 manifest.json")
                val manifestJson = zf.getInputStream(manifestEntry).use { input ->
                    readLimited(input, MAX_MANIFEST_BYTES, "manifest.json 过大")
                }
                val manifest = try {
                    PluginManifest.parse(manifestJson)
                } catch (e: PluginException) {
                    throw PluginInstallException(e.message ?: "manifest.json 非法")
                }
                if (manifest.apiVersion > PLUGIN_API_VERSION) {
                    throw PluginInstallException(
                        "插件需要 API ${manifest.apiVersion}，当前宿主仅支持 $PLUGIN_API_VERSION",
                    )
                }

                staging.deleteRecursively()
                if (!staging.mkdirs()) {
                    throw PluginInstallException("无法创建插件暂存目录")
                }
                val stagingCanonical = staging.canonicalFile
                var total = 0L
                for ((entry, safeName) in entries) {
                    val out = File(staging, safeName)
                    val canonicalOut = out.canonicalFile
                    if (!canonicalOut.path.startsWith(stagingCanonical.path + File.separator)) {
                        throw PluginInstallException("插件包包含路径穿越：$safeName")
                    }
                    if (entry.isDirectory) {
                        if (!canonicalOut.mkdirs() && !canonicalOut.isDirectory) {
                            throw PluginInstallException("无法创建插件子目录：$safeName")
                        }
                        continue
                    }
                    canonicalOut.parentFile?.let { parent ->
                        if (!parent.exists() && !parent.mkdirs()) {
                            throw PluginInstallException("无法创建插件子目录")
                        }
                    }
                    zf.getInputStream(entry).use { input ->
                        canonicalOut.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_UNCOMPRESSED_BYTES) {
                                    throw PluginInstallException("插件解压后体积过大（上限 $MAX_UNCOMPRESSED_BYTES 字节）")
                                }
                                output.write(buf, 0, n)
                            }
                        }
                    }
                }
                // Android 14+（targetSdk>=34）禁止 DexClassLoader 加载可写 dex：
                // 解压完成后把插件内普通文件设为只读（目录保留可写以便删除/升级）。
                makeFilesReadOnly(staging)
                val stagedDex = File(staging, DEX_NAME)
                if (stagedDex.canWrite() || !ensureDexReadOnly(stagedDex)) {
                    throw PluginInstallException("无法将 $DEX_NAME 设为只读")
                }
                val target = File(pluginsDir, manifest.id)
                // 批次 89：升级替换改成「先挪走旧目录 → 换上新的 → 成功后再删旧」，
                // 中途失败可回滚；旧实现先删后改名，rename 一失败插件就整个消失。
                val backup = File(pluginsDir, ".backup-${manifest.id}-${kotlin.math.abs(System.nanoTime())}")
                var movedOld = false
                if (target.exists()) {
                    if (!target.renameTo(backup)) {
                        throw PluginInstallException("无法替换已有插件目录：${manifest.id}")
                    }
                    movedOld = true
                }
                if (!staging.renameTo(target)) {
                    if (movedOld) {
                        target.deleteRecursively()
                        if (!backup.renameTo(target)) {
                            // 批次 90：回滚失败必须把备份位置告诉用户，否则插件等于凭空消失。
                            throw PluginInstallException(
                                "无法写入插件目录：${manifest.id}；旧版本已备份在 ${backup.absolutePath}，请手动恢复",
                            )
                        }
                    }
                    throw PluginInstallException("无法写入插件目录：${manifest.id}")
                }
                // 旧目录删不掉不影响新插件可用；残留交给 recoverBackups 下次启动清理。
                if (movedOld) backup.deleteRecursively()
                return manifest
            }
        } catch (e: PluginInstallException) {
            staging.deleteRecursively()
            throw e
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw PluginInstallException("安装失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 递归把 [root] 下的普通文件设为只读；目录保持可写以便卸载/升级替换。 */
    fun makeFilesReadOnly(root: File) {
        val children = root.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                makeFilesReadOnly(child)
            } else if (child.canWrite()) {
                child.setWritable(false, false)
                child.setReadOnly()
            }
        }
    }

    /**
     * 强制 dex 文件不可写（老安装/升级后兜底），返回最终是否只读。
     * [java.io.File.setWritable] 在失败时返回 false，故以 `!canWrite()` 为准。
     */
    fun ensureDexReadOnly(dexFile: File): Boolean {
        if (!dexFile.isFile) return false
        if (dexFile.canWrite()) {
            dexFile.setWritable(false, false)
            if (dexFile.canWrite()) dexFile.setReadOnly()
        }
        return !dexFile.canWrite()
    }

    private val BACKUP_DIR_NAME = Regex("^\\.backup-(.+)-(\\d+)$")

    /**
     * 启动时收拾 `.backup-<id>-<nano>` 残留（批次 90）：
     * 目标目录缺失说明上次升级中途失败 → 回滚；否则只是清理垃圾。
     * 返回处理成功的目录名，便于诊断。
     */
    fun recoverBackups(pluginsDir: File): List<String> {
        val dirs = pluginsDir.listFiles()
            ?.filter { it.isDirectory && BACKUP_DIR_NAME.matches(it.name) }
            ?: return emptyList()
        val handled = ArrayList<String>()
        for (dir in dirs) {
            val id = BACKUP_DIR_NAME.matchEntire(dir.name)?.groupValues?.get(1) ?: continue
            val target = File(pluginsDir, id)
            val ok = if (!target.exists() && PluginManifest.isValidId(id)) {
                dir.renameTo(target)
            } else {
                dir.deleteRecursively()
            }
            if (ok) handled.add(dir.name)
        }
        return handled
    }

    /**
     * 把 [input] 限长拷到 [dest]（批次 97：本地 zip 导入用）。
     *
     * 这里只管「别把磁盘撑爆」；包体是否合法（zip 结构 / manifest.json / classes.dex / 路径穿越）
     * 仍由 [install] 统一校验，所以调用方不需要额外判断后缀。失败时删除半成品。
     */
    fun copyStreamTo(input: java.io.InputStream, dest: File, maxBytes: Long = MAX_DOWNLOAD_BYTES) {
        dest.parentFile?.let { if (!it.exists()) it.mkdirs() }
        var total = 0L
        try {
            input.use { src ->
                dest.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) {
                            throw PluginInstallException("插件包过大（上限 $maxBytes 字节）")
                        }
                        output.write(buf, 0, n)
                    }
                }
            }
        } catch (e: PluginInstallException) {
            dest.delete()
            throw e
        } catch (e: Exception) {
            dest.delete()
            throw PluginInstallException("读取插件包失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** 删除插件目录（id 必须合法，防止路径穿越）。 */
    fun uninstall(pluginsDir: File, id: String): Boolean {
        if (!PluginManifest.isValidId(id)) return false
        val dir = File(pluginsDir, id)
        return !dir.exists() || dir.deleteRecursively()
    }

    /** 下载插件 zip 到 [dest]；只接受 http/https，带超时与大小上限。 */
    fun download(url: String, dest: File, maxBytes: Long = MAX_DOWNLOAD_BYTES) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            throw PluginInstallException("插件下载地址非法：$url")
        }
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection)
        } catch (e: Exception) {
            throw PluginInstallException("插件下载地址非法：${e.message ?: url}")
        }
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", "Someone-s-calculator")
            val status = connection.responseCode
            if (status !in 200..299) {
                throw PluginInstallException("插件下载失败：HTTP $status")
            }
            val declared = connection.contentLengthLong
            if (declared > maxBytes) {
                throw PluginInstallException("插件包过大（${declared} 字节，上限 $maxBytes）")
            }
            dest.parentFile?.let { if (!it.exists()) it.mkdirs() }
            var total = 0L
            connection.inputStream.use { input ->
                dest.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) {
                            throw PluginInstallException("插件包过大（上限 $maxBytes 字节）")
                        }
                        output.write(buf, 0, n)
                    }
                }
            }
        } catch (e: PluginInstallException) {
            dest.delete()
            throw e
        } catch (e: SocketTimeoutException) {
            dest.delete()
            throw PluginInstallException("插件下载超时：${e.message ?: "网络超时"}")
        } catch (e: IOException) {
            dest.delete()
            throw PluginInstallException("插件下载失败：${e.message ?: e.javaClass.simpleName}")
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(input: java.io.InputStream, limit: Int, message: String): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > limit) {
                throw PluginInstallException(message)
            }
            out.write(buf, 0, n)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
