package com.nonvioce.cal.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 批次 77：插件层单测补齐（manifest / registry / installer 上限与安全 / manager 容错 /
 * loader 源码契约与 cause 链 / R8 proguard 回归）。
 */
class Batch77PluginTest {

    private class MemoryStateStore : PluginStateStore {
        val enabledMap = mutableMapOf<String, Boolean>()
        val errorMap = mutableMapOf<String, String>()
        override fun isEnabled(id: String): Boolean = enabledMap[id] ?: true
        override fun setEnabled(id: String, enabled: Boolean) {
            enabledMap[id] = enabled
        }
        override fun getError(id: String): String? = errorMap[id]
        override fun setError(id: String, error: String?) {
            if (error == null) errorMap.remove(id) else errorMap[id] = error
        }
        override fun remove(id: String) {
            enabledMap.remove(id)
            errorMap.remove(id)
        }
    }

    private fun tempDir(): File = Files.createTempDirectory("calc-plugin-b77").toFile()

    private fun manifestJson(
        id: String = "calc.sample",
        name: String = "示例插件",
        version: String = "1.0.0",
        apiVersion: String = "1",
        minAppVersion: String = "1.2.5",
        entry: String = "com.example.plugin.SampleEntry",
        description: String? = "测试插件",
        permissions: String? = null,
    ): String {
        val fields = mutableListOf(
            "\"id\":\"$id\"",
            "\"name\":\"$name\"",
            "\"version\":\"$version\"",
            "\"apiVersion\":$apiVersion",
            "\"minAppVersion\":\"$minAppVersion\"",
            "\"entry\":\"$entry\"",
        )
        if (description != null) fields.add("\"description\":\"$description\"")
        if (permissions != null) fields.add("\"permissions\":$permissions")
        return "{${fields.joinToString(",")}}"
    }

    private fun writeZip(file: File, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(file.outputStream()).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    private fun validZip(file: File, manifest: String = manifestJson()): File {
        writeZip(
            file,
            listOf(
                "manifest.json" to manifest.toByteArray(Charsets.UTF_8),
                "classes.dex" to byteArrayOf(0x64, 0x65, 0x78, 0x0a, 0x00, 0x01),
                "assets/readme.txt" to "hello plugin".toByteArray(Charsets.UTF_8),
            ),
        )
        return file
    }

    private fun expectPluginError(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (_: PluginException) {
        }
    }

    private fun expectInstallError(message: String, contains: String? = null, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (e: PluginInstallException) {
            assertTrue("错误信息应可读：${e.message}", !e.message.isNullOrBlank())
            if (contains != null) {
                assertTrue("错误信息应包含「$contains」：${e.message}", e.message.orEmpty().contains(contains))
            }
        }
    }

    private fun expectRegistryError(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (_: PluginRegistryException) {
        }
    }

    // ---------------------------------------------------------------- manifest 全字段与边界

    @Test
    fun manifestAcceptsNumericStringApiVersionAndBoundaryIds() {
        val parsed = PluginManifest.parse(manifestJson(apiVersion = "\"1\"", permissions = "[]"))
        assertEquals(1, parsed.apiVersion)
        assertTrue(parsed.permissions.isEmpty())
        assertEquals("", PluginManifest.parse(manifestJson(description = null)).description)

        val id64 = "a" + "b".repeat(63)
        assertEquals(64, id64.length)
        assertTrue(PluginManifest.isValidId(id64))
        assertFalse(PluginManifest.isValidId(id64 + "c"))
        assertTrue(PluginManifest.isValidId("a-b_c.1"))
        assertFalse(PluginManifest.isValidId("A.b"))
        assertFalse(PluginManifest.isValidId(".a"))
        assertFalse(PluginManifest.isValidId("-a"))
        assertFalse(PluginManifest.isValidId("a/b"))
        assertFalse(PluginManifest.isValidId(""))
        assertTrue(PluginManifest.parse(manifestJson(entry = "_A.B_2")).entry == "_A.B_2")
    }

    @Test
    fun manifestRejectsBadTypesAndInvalidPermissions() {
        expectPluginError("name 非字符串应拒绝") { PluginManifest.parse(manifestJson(name = "true").replace("\"true\"", "true")) }
        expectPluginError("apiVersion 非数字应拒绝") { PluginManifest.parse(manifestJson(apiVersion = "\"abc\"")) }
        expectPluginError("apiVersion 布尔应拒绝") { PluginManifest.parse(manifestJson(apiVersion = "true")) }
        expectPluginError("apiVersion 为 0 应拒绝") { PluginManifest.parse(manifestJson(apiVersion = "0")) }
        expectPluginError("apiVersion 为负应拒绝") { PluginManifest.parse(manifestJson(apiVersion = "-1")) }
        expectPluginError("entry 含空格应拒绝") { PluginManifest.parse(manifestJson(entry = "com.example. Entry")) }
        expectPluginError("entry 以数字开头应拒绝") { PluginManifest.parse(manifestJson(entry = "com.1Entry")) }
        expectPluginError("entry 双点应拒绝") { PluginManifest.parse(manifestJson(entry = "com..Entry")) }
        expectPluginError("permissions 含数字项应拒绝") {
            PluginManifest.parse(manifestJson(permissions = "[1]"))
        }
        expectPluginError("permissions 含空白项应拒绝") {
            PluginManifest.parse(manifestJson(permissions = "[\"engine\",\" \"]"))
        }
    }

    // ---------------------------------------------------------------- registry 公开数据与边界

    @Test
    fun officialPublicIndexFixtureParses() {
        val stream = javaClass.classLoader!!.getResourceAsStream("plugins/index.json")
            ?: error("缺少测试资源 plugins/index.json")
        val json = stream.use { it.readBytes().toString(Charsets.UTF_8) }
        val list = PluginRegistry.parse(json)
        assertEquals(1, list.size)
        val p = list.single()
        assertEquals("math-tools", p.id)
        assertEquals("高中数学工具", p.name)
        assertEquals("1.0.0", p.version)
        assertEquals("1.2.5", p.minAppVersion)
        assertEquals("2035dd519428eb3954d9290fa3947055c82c9e926e400ddde8e799ae6baaf701", p.sha256)
        assertEquals(131779L, p.sizeBytes)
        assertEquals(
            "https://github.com/nonvioce/Someone-s-calculator/releases/download/" +
                "plugin-math-tools-v1.0.0/math-tools-1.0.0.zip",
            p.url,
        )
        assertTrue(p.description.contains("17"))
    }

    @Test
    fun registryHandlesEmptyIndexCaseInsensitiveShaAndSizeTypes() {
        assertTrue(PluginRegistry.parse("{\"plugins\":[]}").isEmpty())
        val shaUpper = "ABCDEF".repeat(10) + "ABCD"
        val list = PluginRegistry.parse(
            "{\"plugins\":[{\"id\":\"calc.a\",\"name\":\"A\",\"version\":\"1\"," +
                "\"sha256\":\"$shaUpper\",\"sizeBytes\":\"123\",\"url\":\"http://example.com/a.zip\"}]}",
        )
        assertEquals(shaUpper.lowercase(), list[0].sha256)
        assertEquals(123L, list[0].sizeBytes)
        assertEquals("http://example.com/a.zip", list[0].url)
        expectRegistryError("sizeBytes 非整数应拒绝") {
            PluginRegistry.parse(
                "{\"plugins\":[{\"id\":\"calc.a\",\"name\":\"A\",\"version\":\"1\"," +
                    "\"sizeBytes\":\"1.5\",\"url\":\"https://example.com/a.zip\"}]}",
            )
        }
        expectRegistryError("空 id 应拒绝") {
            PluginRegistry.parse(
                "{\"plugins\":[{\"id\":\" \",\"name\":\"A\",\"version\":\"1\",\"url\":\"https://example.com/a.zip\"}]}",
            )
        }
        expectRegistryError("fetch 非法 scheme 应拒绝") { PluginRegistry.fetch("file:///tmp/index.json") }
    }

    // ---------------------------------------------------------------- installer 安全/上限/只读/卸载

    @Test
    fun sha256KnownVectorAndCaseInsensitiveMatch() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            PluginInstaller.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
        val root = tempDir()
        try {
            val zip = validZip(File(root, "sample.zip"))
            val sha = PluginInstaller.sha256Hex(zip)
            val manifest = PluginInstaller.install(zip, File(root, "plugins"), sha.uppercase())
            assertEquals("calc.sample", manifest.id)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun normalizeEntryNameRejectsAllUnsafeShapesAndAcceptsNormal() {
        assertEquals("manifest.json", PluginInstaller.normalizeEntryName("manifest.json"))
        assertEquals("assets/a/b.txt", PluginInstaller.normalizeEntryName("assets/a/b.txt"))
        assertEquals("assets/", PluginInstaller.normalizeEntryName("assets/"))
        for (bad in listOf(
            "", "/", "/a.txt", "../evil.txt", "a/../../evil.txt", "./a.txt", "a/./b.txt",
            "a//b.txt", "a\\b.txt", "c:/evil.txt", "a\u0000b.txt", "a/..", "..",
        )) {
            expectInstallError("非法条目 $bad 应拒绝") { PluginInstaller.normalizeEntryName(bad) }
        }
    }

    @Test
    fun installerRejectsDuplicateEntriesWithRawZip() {
        val root = tempDir()
        try {
            val zip = File(root, "dup.zip")
            rawZip(
                zip,
                listOf(
                    "manifest.json" to manifestJson().toByteArray(Charsets.UTF_8),
                    "classes.dex" to byteArrayOf(0x64, 0x65, 0x78, 0x0a),
                    "assets/a.txt" to "one".toByteArray(Charsets.UTF_8),
                    "assets/a.txt" to "two".toByteArray(Charsets.UTF_8),
                ),
            )
            val pluginsDir = File(root, "plugins")
            expectInstallError("重复条目应拒绝", "重复路径") { PluginInstaller.install(zip, pluginsDir) }
            assertFalse(File(pluginsDir, "calc.sample").exists())
            assertFalse("暂存目录应清理", pluginsDir.listFiles().orEmpty().any { it.name.startsWith(".staging") })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun installerEnforcesEntryCountAndManifestSizeLimits() {
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")

            val many = File(root, "many.zip")
            ZipOutputStream(many.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifestJson().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(byteArrayOf(1))
                zos.closeEntry()
                for (i in 0 until 2047) {
                    zos.putNextEntry(ZipEntry("f/$i.txt"))
                    zos.closeEntry()
                }
            }
            expectInstallError("超过 2048 条目应拒绝", "条目过多") { PluginInstaller.install(many, pluginsDir) }

            val bigManifest = File(root, "big-manifest.zip")
            writeZip(
                bigManifest,
                listOf(
                    "manifest.json" to ByteArray(256 * 1024 + 1) { ' '.code.toByte() },
                    "classes.dex" to byteArrayOf(1),
                ),
            )
            expectInstallError("manifest 过大应拒绝", "过大") { PluginInstaller.install(bigManifest, pluginsDir) }
            assertTrue(pluginsDir.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun installerEnforcesUncompressedSizeLimit() {
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val zip = File(root, "big.zip")
            ZipOutputStream(zip.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(manifestJson().toByteArray(Charsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(byteArrayOf(1))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/big.bin"))
                val chunk = ByteArray(64 * 1024)
                var remaining = 64 * 1024 * 1024 + 1024
                while (remaining > 0) {
                    val n = minOf(chunk.size, remaining)
                    zos.write(chunk, 0, n)
                    remaining -= n
                }
                zos.closeEntry()
            }
            expectInstallError("解压总大小超 64MiB 应拒绝", "体积过大") {
                PluginInstaller.install(zip, pluginsDir)
            }
            assertFalse(File(pluginsDir, "calc.sample").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun installerUninstallAndDexReadOnlyEdgeCases() {
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val zip = validZip(File(root, "sample.zip"))
            PluginInstaller.install(zip, pluginsDir)
            val installed = File(pluginsDir, "calc.sample")
            assertTrue(installed.isDirectory)
            assertTrue("目录保持可写便于卸载/升级", installed.canWrite())
            assertFalse(File(installed, "classes.dex").canWrite())
            assertTrue(PluginInstaller.uninstall(pluginsDir, "calc.sample"))
            assertFalse(installed.exists())
            assertTrue("不存在也算卸载成功", PluginInstaller.uninstall(pluginsDir, "calc.sample"))
            assertFalse("非法 id 拒绝卸载", PluginInstaller.uninstall(pluginsDir, "../calc.sample"))
            assertFalse("非法 id 不碰文件", File(root, "calc.sample").exists())
            assertFalse("缺失文件 ensureDexReadOnly 返回 false",
                PluginInstaller.ensureDexReadOnly(File(root, "missing.dex")))
            expectInstallError("安装不存在的 zip 应报错", "不存在") {
                PluginInstaller.install(File(root, "nope.zip"), pluginsDir)
            }
            expectInstallError("下载非法 URL 应拒绝", "地址非法") {
                PluginInstaller.download("file:///tmp/a.zip", File(root, "d.zip"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- manager 容错与状态

    @Test
    fun managerScansOnlyValidPluginDirectories() {
        // 批次 99：F-Droid 版不含插件能力，这些用例只在 full 变体下有意义。
        org.junit.Assume.assumeFalse("F-Droid 版不含插件", com.nonvioce.cal.BuildConfig.FDROID)
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val store = MemoryStateStore()
            val manager = PluginManager(pluginsDir, store)
            manager.install(validZip(File(root, "sample.zip")))

            File(pluginsDir, ".hidden").apply { mkdirs() }
            File(pluginsDir, "no-manifest").mkdirs()
            File(pluginsDir, "bad-json").apply {
                mkdirs()
                File(this, "manifest.json").writeText("{broken")
            }
            File(pluginsDir, "dir-mismatch").apply {
                mkdirs()
                File(this, "manifest.json").writeText(manifestJson(id = "calc.other"))
            }
            val list = manager.listInstalled()
            assertEquals(1, list.size)
            assertEquals("calc.sample", list[0].manifest.id)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun managerDisableAndReenableClearErrorsAndRejectBadUrls() {
        // 批次 99：F-Droid 版不含插件能力，这些用例只在 full 变体下有意义。
        org.junit.Assume.assumeFalse("F-Droid 版不含插件", com.nonvioce.cal.BuildConfig.FDROID)
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val store = MemoryStateStore()
            val manager = PluginManager(pluginsDir, store)
            manager.install(validZip(File(root, "sample.zip")))
            store.setError("calc.sample", "旧错误")
            assertTrue(manager.setEnabled("calc.sample", false))
            assertFalse(store.isEnabled("calc.sample"))
            assertNull("禁用清空错误", store.getError("calc.sample"))
            assertTrue(manager.setEnabled("calc.sample", true))
            assertNull("启用清空错误", store.getError("calc.sample"))

            val before = pluginsDir.listFiles().orEmpty().map { it.name }.toSet()
            expectInstallError("非 http url 安装应拒绝", "地址非法") {
                manager.installFromUrl("file:///tmp/evil.zip")
            }
            val after = pluginsDir.listFiles().orEmpty().map { it.name }.toSet()
            assertEquals("失败的下载不留临时文件", before, after)
        } finally {
            root.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- loader / proguard / 校验脚本回归

    @Test
    fun loaderSourceContractCoversEntryApiAndCauseMessages() {
        val loader = findMainSource("java/com/nonvioce/cal/plugin/PluginLoader.kt")
        assertTrue(loader.contains("InMemoryDexClassLoader("))
        assertTrue(loader.contains("ByteBuffer.allocateDirect"))
        assertTrue(loader.contains("Build.VERSION.SDK_INT >= Build.VERSION_CODES.O"))
        assertTrue(loader.contains("DexClassLoader("))
        assertTrue(loader.contains("ensureDexReadOnly(dexFile)"))
        assertTrue(loader.contains("入口类未实现 PluginEntry："))
        assertTrue(loader.contains("插件需要 API \${manifest.apiVersion}，当前宿主仅支持 \$PLUGIN_API_VERSION"))
        assertTrue(loader.contains("isAssignableFrom"))
        assertTrue(loader.contains("catch (t: Throwable)"))
        assertTrue(loader.contains("describeThrowable(t)"))
        assertTrue(loader.contains("caused by"))
        val installer = findMainSource("java/com/nonvioce/cal/plugin/PluginInstaller.kt")
        assertTrue(installer.contains("插件需要 API \${manifest.apiVersion}，当前宿主仅支持 \$PLUGIN_API_VERSION"))
        assertTrue(installer.contains("makeFilesReadOnly(staging)"))
        assertTrue(installer.contains("MAX_ENTRIES = 2048"))
        assertTrue(installer.contains("MAX_MANIFEST_BYTES = 256 * 1024"))
        assertTrue(installer.contains("MAX_UNCOMPRESSED_BYTES = 64L * 1024 * 1024"))
    }

    @Test
    fun proguardKeepRulesAndRuntimeCheckerCoverPluginContract() {
        val proguard = repoFile("native/app/proguard-rules.pro")
        for (name in listOf(
            "com.nonvioce.cal.plugin.PluginEntry",
            "com.nonvioce.cal.plugin.PluginHost",
            "com.nonvioce.cal.plugin.PluginToolPage",
            "com.nonvioce.cal.plugin.PluginConsoleCommand",
        )) {
            assertTrue("proguard 缺 keep $name", proguard.contains("-keep") && proguard.contains(name))
        }
        assertTrue(proguard.contains("-keep class kotlin.** { *; }"))
        assertTrue(proguard.contains("-keep class com.google.android.material.** { *; }"))
        assertTrue(proguard.contains("-keep class androidx.appcompat.** { *; }"))
        assertTrue("保留 -repackageclasses 压缩但已靠 keep 保护契约", proguard.contains("-repackageclasses 'x'"))

        val checker = repoFile("native/scripts/check_plugin_runtime.py")
        for (desc in listOf(
            "kotlin/collections/CollectionsKt",
            "kotlin/jvm/internal/Intrinsics",
            "com/google/android/material/materialswitch/MaterialSwitch",
        )) {
            assertTrue("check_plugin_runtime 缺 $desc", checker.contains(desc))
        }
        for (api in listOf(
            "com/nonvioce/cal/plugin/PluginEntry",
            "com/nonvioce/cal/plugin/PluginHost",
            "com/nonvioce/cal/plugin/PluginToolPage",
            "com/nonvioce/cal/plugin/PluginConsoleCommand",
        )) {
            assertTrue("check_plugin_runtime 缺 $api", checker.contains(api))
        }
    }

    @Test
    fun describeThrowableHandlesMissingMessageAndDepthLimit() {
        assertEquals("IllegalStateException", PluginLoader.describeThrowable(IllegalStateException()))
        var deepest: Throwable = RuntimeException("e0")
        for (i in 1..7) deepest = RuntimeException("e$i", deepest)
        val text = PluginLoader.describeThrowable(deepest)
        assertTrue(text.startsWith("RuntimeException：e7"))
        assertTrue(text.contains("caused by RuntimeException：e2"))
        assertFalse("最多 6 层，不输出 e1", text.contains("e1"))
        assertTrue(text.split("← caused by").size == 6)
    }

    // ---------------------------------------------------------------- helpers

    private fun repoFile(relative: String): String {
        val candidates = listOf(
            File(relative),
            File("../$relative"),
            File("../../$relative"),
            File("../../../$relative"),
        )
        return candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到仓库文件 $relative（cwd=${File(".").absolutePath}）")
    }

    private fun findMainSource(relative: String): String {
        val candidates = listOf(
            File("src/main/$relative"),
            File("app/src/main/$relative"),
            File("native/app/src/main/$relative"),
        )
        return candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")
    }

    private fun rawZip(file: File, entries: List<Pair<String, ByteArray>>) {
        fun le16(v: Int): ByteArray = byteArrayOf((v and 0xff).toByte(), ((v ushr 8) and 0xff).toByte())
        fun le32(v: Long): ByteArray = byteArrayOf(
            (v and 0xff).toByte(),
            ((v ushr 8) and 0xff).toByte(),
            ((v ushr 16) and 0xff).toByte(),
            ((v ushr 24) and 0xff).toByte(),
        )
        val out = ByteArrayOutputStream()
        val central = ByteArrayOutputStream()
        for ((name, data) in entries) {
            val nameBytes = name.toByteArray(Charsets.UTF_8)
            val crc = CRC32().apply { update(data) }.value
            val offset = out.size().toLong()
            out.write(le32(0x04034b50L))
            out.write(le16(20))
            out.write(le16(0))
            out.write(le16(0))
            out.write(le16(0))
            out.write(le16(0))
            out.write(le32(crc))
            out.write(le32(data.size.toLong()))
            out.write(le32(data.size.toLong()))
            out.write(le16(nameBytes.size))
            out.write(le16(0))
            out.write(nameBytes)
            out.write(data)

            central.write(le32(0x02014b50L))
            central.write(le16(20))
            central.write(le16(20))
            central.write(le16(0))
            central.write(le16(0))
            central.write(le16(0))
            central.write(le16(0))
            central.write(le32(crc))
            central.write(le32(data.size.toLong()))
            central.write(le32(data.size.toLong()))
            central.write(le16(nameBytes.size))
            central.write(le16(0))
            central.write(le16(0))
            central.write(le16(0))
            central.write(le16(0))
            central.write(le32(0))
            central.write(le32(offset))
            central.write(nameBytes)
        }
        val cdOffset = out.size().toLong()
        val cd = central.toByteArray()
        out.write(cd)
        out.write(le32(0x06054b50L))
        out.write(le16(0))
        out.write(le16(0))
        out.write(le16(entries.size))
        out.write(le16(entries.size))
        out.write(le32(cd.size.toLong()))
        out.write(le32(cdOffset))
        out.write(le16(0))
        file.writeBytes(out.toByteArray())
    }
}
