package com.nonvioce.cal.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 批次 63：插件系统纯逻辑单测（manifest / registry / zip 安装 / PluginManager 状态）。 */
class PluginSystemTest {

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

    private fun tempDir(): File = Files.createTempDirectory("calc-plugin-test").toFile()

    private fun manifestJson(
        id: String = "calc.sample",
        name: String = "示例插件",
        version: String = "1.0.0",
        apiVersion: Int = 1,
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
        } catch (e: PluginException) {
            // expected
        }
    }

    private fun expectRegistryError(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (e: PluginRegistryException) {
            // expected
        }
    }

    private fun expectInstallError(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (e: PluginInstallException) {
            assertTrue("错误信息应可读：${e.message}", !e.message.isNullOrBlank())
        }
    }

    // ---------------------------------------------------------------- manifest

    @Test
    fun manifestParsesValidFieldsAndDefaults() {
        val full = PluginManifest.parse(
            manifestJson(permissions = "[\"engine\",\"storage\"]"),
        )
        assertEquals("calc.sample", full.id)
        assertEquals("示例插件", full.name)
        assertEquals("1.0.0", full.version)
        assertEquals(1, full.apiVersion)
        assertEquals("1.2.5", full.minAppVersion)
        assertEquals("com.example.plugin.SampleEntry", full.entry)
        assertEquals("测试插件", full.description)
        assertEquals(listOf("engine", "storage"), full.permissions)

        val minimal = PluginManifest.parse(manifestJson(description = null))
        assertEquals("", minimal.description)
        assertTrue(minimal.permissions.isEmpty())
        assertTrue(PluginManifest.isValidId("calc.sample"))
        assertFalse(PluginManifest.isValidId("../evil"))
    }

    @Test
    fun manifestRejectsMalformedAndMissingFields() {
        expectPluginError("坏 JSON 应拒绝") { PluginManifest.parse("{not json") }
        expectPluginError("数组不是 manifest 对象") { PluginManifest.parse("[]") }
        val missing = listOf("id", "name", "version", "apiVersion", "minAppVersion", "entry")
        for (key in missing) {
            val fields = mutableMapOf(
                "id" to "\"calc.sample\"",
                "name" to "\"示例插件\"",
                "version" to "\"1.0.0\"",
                "apiVersion" to "1",
                "minAppVersion" to "\"1.2.5\"",
                "entry" to "\"com.example.Entry\"",
            )
            fields.remove(key)
            val json = fields.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
            expectPluginError("缺少 $key 应拒绝") { PluginManifest.parse(json) }
        }
        expectPluginError("非法 id") { PluginManifest.parse(manifestJson(id = "../evil")) }
        expectPluginError("空 name") { PluginManifest.parse(manifestJson(name = " ")) }
        expectPluginError("apiVersion=0") { PluginManifest.parse(manifestJson(apiVersion = 0)) }
        expectPluginError("entry 非法") { PluginManifest.parse(manifestJson(entry = "com..Entry")) }
        expectPluginError("permissions 非数组") {
            PluginManifest.parse(manifestJson(permissions = "\"engine\""))
        }
    }

    // ---------------------------------------------------------------- registry

    @Test
    fun registryParsesValidIndexAndOptionalSize() {
        val sha = "a".repeat(64)
        val json = """
            {"plugins":[
              {"id":"calc.sample","name":"示例插件","version":"1.0.0",
               "description":"说明","minAppVersion":"1.2.5","sha256":"$sha",
               "url":"https://github.com/nonvioce/example/releases/download/v1/plugin.zip",
               "sizeBytes":12345},
              {"id":"calc.other","name":"另一个","version":"2.0","url":"https://example.com/a.zip"}
            ]}
        """.trimIndent()
        val list = PluginRegistry.parse(json)
        assertEquals(2, list.size)
        val first = list[0]
        assertEquals("calc.sample", first.id)
        assertEquals(sha, first.sha256)
        assertEquals(12345L, first.sizeBytes)
        assertEquals("https://github.com/nonvioce/example/releases/download/v1/plugin.zip", first.url)
        val second = list[1]
        assertNull(second.sha256)
        assertNull(second.sizeBytes)
        assertEquals("", second.description)
        assertEquals("", second.minAppVersion)
    }

    @Test
    fun registryRejectsBadIndex() {
        expectRegistryError("坏 JSON") { PluginRegistry.parse("not json") }
        expectRegistryError("缺 plugins") { PluginRegistry.parse("{}") }
        expectRegistryError("plugins 非数组") { PluginRegistry.parse("{\"plugins\":{}}") }
        expectRegistryError("条目非对象") { PluginRegistry.parse("{\"plugins\":[1]}") }
        expectRegistryError("缺 name") {
            PluginRegistry.parse(
                "{\"plugins\":[{\"id\":\"calc.a\",\"version\":\"1\",\"url\":\"https://example.com/a.zip\"}]}",
            )
        }
        expectRegistryError("缺 url") {
            PluginRegistry.parse(
                "{\"plugins\":[{\"id\":\"calc.a\",\"name\":\"A\",\"version\":\"1\"}]}",
            )
        }
        expectRegistryError("非 http(s) url") {
            PluginRegistry.parse(
                "{\"plugins\":[{\"id\":\"calc.a\",\"name\":\"A\",\"version\":\"1\",\"url\":\"file:///tmp/a.zip\"}]}",
            )
        }
        expectRegistryError("非法 id") {
            PluginRegistry.parse(
                "{\"plugins\":[{\"id\":\"../a\",\"name\":\"A\",\"version\":\"1\",\"url\":\"https://example.com/a.zip\"}]}",
            )
        }
        expectRegistryError("重复 id") {
            PluginRegistry.parse(
                "{\"plugins\":[" +
                    "{\"id\":\"calc.a\",\"name\":\"A\",\"version\":\"1\",\"url\":\"https://example.com/a.zip\"}," +
                    "{\"id\":\"calc.a\",\"name\":\"B\",\"version\":\"2\",\"url\":\"https://example.com/b.zip\"}]}",
            )
        }
        expectRegistryError("非法 sha256") {
            PluginRegistry.parse(
                "{\"plugins\":[{\"id\":\"calc.a\",\"name\":\"A\",\"version\":\"1\"," +
                    "\"sha256\":\"xyz\",\"url\":\"https://example.com/a.zip\"}]}",
            )
        }
        expectRegistryError("非法 sizeBytes") {
            PluginRegistry.parse(
                "{\"plugins\":[{\"id\":\"calc.a\",\"name\":\"A\",\"version\":\"1\"," +
                    "\"sizeBytes\":-1,\"url\":\"https://example.com/a.zip\"}]}",
            )
        }
    }

    @Test
    fun registryDefaultUrlIsGithubRawIndexWithShaCheck() {
        assertEquals(
            "https://raw.githubusercontent.com/nonvioce/Someone-s-calculator/main/plugins/index.json",
            PluginRegistry.DEFAULT_REGISTRY_URL,
        )
    }

    // ---------------------------------------------------------------- zip 安装

    @Test
    fun installerInstallsValidZipAndVerifiesSha256() {
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val zip = validZip(File(root, "sample.zip"))
            val sha = PluginInstaller.sha256Hex(zip)
            val manifest = PluginInstaller.install(zip, pluginsDir, sha)
            assertEquals("calc.sample", manifest.id)
            val installed = File(pluginsDir, "calc.sample")
            assertTrue(File(installed, "manifest.json").isFile)
            assertTrue(File(installed, "classes.dex").isFile)
            assertEquals("hello plugin", File(installed, "assets/readme.txt").readText())
            assertFalse("安装后 classes.dex 必须只读（Android 14+ 禁止加载可写 dex）", File(installed, "classes.dex").canWrite())
            assertFalse("安装后插件内普通文件应只读", File(installed, "assets/readme.txt").canWrite())
            assertTrue("安装后插件目录仍保留可写以便卸载/升级", installed.canWrite())
            assertFalse(
                "安装完成后不应残留暂存目录",
                pluginsDir.listFiles().orEmpty().any { it.name.startsWith(".staging") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun ensureDexReadOnlyMakesLegacyWritableDexReadOnly() {
        val root = tempDir()
        try {
            val dex = File(root, "classes.dex")
            dex.writeBytes(byteArrayOf(0x64, 0x65, 0x78))
            assertTrue(dex.canWrite())
            assertTrue(PluginInstaller.ensureDexReadOnly(dex))
            assertFalse("老安装的可写 dex 加载前应被改为只读", dex.canWrite())
            assertFalse("已只读文件保持只读", dex.canWrite())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun installerRejectsShaMismatch() {
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val zip = validZip(File(root, "sample.zip"))
            expectInstallError("sha256 不匹配应拒绝") {
                PluginInstaller.install(zip, pluginsDir, "0".repeat(64))
            }
            assertFalse(File(pluginsDir, "calc.sample").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun installerRejectsMissingManifestOrDexAndUnsupportedApi() {
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val noManifest = File(root, "no-manifest.zip")
            writeZip(noManifest, listOf("classes.dex" to byteArrayOf(1)))
            expectInstallError("缺 manifest 应拒绝") {
                PluginInstaller.install(noManifest, pluginsDir)
            }

            val noDex = File(root, "no-dex.zip")
            writeZip(
                noDex,
                listOf("manifest.json" to manifestJson().toByteArray(Charsets.UTF_8)),
            )
            expectInstallError("缺 classes.dex 应拒绝") {
                PluginInstaller.install(noDex, pluginsDir)
            }

            val badApi = validZip(File(root, "bad-api.zip"), manifestJson(apiVersion = 99))
            expectInstallError("不支持的 apiVersion 应拒绝") {
                PluginInstaller.install(badApi, pluginsDir)
            }
            assertTrue(pluginsDir.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun installerRejectsZipPathTraversalAndUnsafeEntries() {
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val unsafeNames = listOf(
                "../evil.txt",
                "assets/../../evil.txt",
                "/abs.txt",
                "a\\b.txt",
                "c:/evil.txt",
                "a//b.txt",
                "./dot.txt",
            )
            for ((index, unsafe) in unsafeNames.withIndex()) {
                val zip = File(root, "unsafe-$index.zip")
                writeZip(
                    zip,
                    listOf(
                        "manifest.json" to manifestJson().toByteArray(Charsets.UTF_8),
                        "classes.dex" to byteArrayOf(1),
                        unsafe to "evil".toByteArray(Charsets.UTF_8),
                    ),
                )
                expectInstallError("非法路径 $unsafe 应拒绝") {
                    PluginInstaller.install(zip, pluginsDir)
                }
                assertFalse("不得写出目标目录：${File(root, "evil.txt")}", File(root, "evil.txt").exists())
                assertFalse("不得写出绝对路径文件", File("/abs.txt").exists())
            }
            assertTrue(File(pluginsDir, "calc.sample").listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- PluginManager

    @Test
    fun managerPersistsEnableDisableAndUninstall() {
        // 批次 99：F-Droid 版不含插件能力，这些用例只在 full 变体下有意义。
        org.junit.Assume.assumeFalse("F-Droid 版不含插件", com.nonvioce.cal.BuildConfig.FDROID)
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val store = MemoryStateStore()
            val manager = PluginManager(pluginsDir, store)
            val zip = validZip(File(root, "sample.zip"))
            manager.install(zip)

            var list = manager.listInstalled()
            assertEquals(1, list.size)
            assertTrue("安装后默认启用", list[0].enabled)
            assertNull(list[0].error)

            assertTrue(manager.setEnabled("calc.sample", false))
            list = PluginManager(pluginsDir, store).listInstalled()
            assertFalse("禁用状态持久化", list[0].enabled)
            assertFalse(store.enabledMap["calc.sample"] ?: true)

            val second = PluginManager(pluginsDir, store)
            assertTrue(second.setEnabled("calc.sample", true))
            assertTrue(second.listInstalled()[0].enabled)

            assertTrue(second.uninstall("calc.sample"))
            assertFalse(File(pluginsDir, "calc.sample").exists())
            assertTrue(second.listInstalled().isEmpty())
            assertNull(store.enabledMap["calc.sample"])
            assertNull(store.errorMap["calc.sample"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun managerRecordsAndClearsLoadError() {
        // 批次 99：F-Droid 版不含插件能力，这些用例只在 full 变体下有意义。
        org.junit.Assume.assumeFalse("F-Droid 版不含插件", com.nonvioce.cal.BuildConfig.FDROID)
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val store = MemoryStateStore()
            val manager = PluginManager(pluginsDir, store)
            manager.install(validZip(File(root, "sample.zip")))
            store.setError("calc.sample", "dex 加载失败")
            var item = manager.listInstalled().single()
            assertEquals("dex 加载失败", item.error)

            assertTrue(manager.setEnabled("calc.sample", true))
            item = manager.listInstalled().single()
            assertNull("重新启用清空错误", item.error)

            store.setError("calc.sample", "又失败了")
            manager.install(validZip(File(root, "sample.zip")))
            item = manager.listInstalled().single()
            assertNull("覆盖安装清空错误", item.error)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun managerInstallUpdateReplacesOldFiles() {
        // 批次 99：F-Droid 版不含插件能力，这些用例只在 full 变体下有意义。
        org.junit.Assume.assumeFalse("F-Droid 版不含插件", com.nonvioce.cal.BuildConfig.FDROID)
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val manager = PluginManager(pluginsDir, MemoryStateStore())
            val v1 = File(root, "v1.zip")
            writeZip(
                v1,
                listOf(
                    "manifest.json" to manifestJson(version = "1.0.0").toByteArray(Charsets.UTF_8),
                    "classes.dex" to byteArrayOf(1),
                    "assets/old.txt" to "old".toByteArray(Charsets.UTF_8),
                ),
            )
            manager.install(v1)
            assertTrue(File(pluginsDir, "calc.sample/assets/old.txt").isFile)

            val v2 = File(root, "v2.zip")
            writeZip(
                v2,
                listOf(
                    "manifest.json" to manifestJson(version = "2.0.0").toByteArray(Charsets.UTF_8),
                    "classes.dex" to byteArrayOf(2),
                    "assets/new.txt" to "new".toByteArray(Charsets.UTF_8),
                ),
            )
            manager.install(v2)
            val item = manager.listInstalled().single()
            assertEquals("2.0.0", item.manifest.version)
            assertFalse("更新应替换旧目录", File(pluginsDir, "calc.sample/assets/old.txt").exists())
            assertTrue(File(pluginsDir, "calc.sample/assets/new.txt").isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun managerRejectsCorruptZipAndInvalidIds() {
        val root = tempDir()
        try {
            val pluginsDir = File(root, "plugins")
            val manager = PluginManager(pluginsDir, MemoryStateStore())
            val corrupt = File(root, "corrupt.zip")
            corrupt.writeText("not a zip", Charsets.UTF_8)
            expectInstallError("损坏 zip 应拒绝") { manager.install(corrupt) }
            assertTrue(manager.listInstalled().isEmpty())

            assertFalse(manager.uninstall("../calc.sample"))
            assertFalse(manager.setEnabled("../calc.sample", false))
            assertFalse(manager.setEnabled("calc.sample", true))
            assertTrue(manager.listInstalled().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun extensionIdValidationAndLoaderSourceContract() {
        assertTrue(PLUGIN_API_VERSION >= 1)
        // 真类加载器需要设备/Android 运行时；JVM 侧锁源码契约（CI 报告说明）。
        val loader = findMainSource("java/com/nonvioce/cal/plugin/PluginLoader.kt")
        assertTrue("API 26+ 必须使用 InMemoryDexClassLoader", loader.contains("InMemoryDexClassLoader("))
        assertTrue("必须用 direct ByteBuffer 加载 dex", loader.contains("ByteBuffer.allocateDirect"))
        assertTrue("API 26+ 分支", loader.contains("Build.VERSION.SDK_INT >= Build.VERSION_CODES.O"))
        assertTrue("低版本回退 DexClassLoader", loader.contains("DexClassLoader("))
        assertTrue("必须捕获 Throwable", loader.contains("catch (t: Throwable)"))
        assertTrue(
            "入口必须实现 PluginEntry",
            loader.contains("isAssignableFrom") && loader.contains("PluginEntry::class.java"),
        )
        assertTrue("必须调用 onCreate(host)", loader.contains("entry.onCreate(host)"))
        assertTrue("API 版本不兼容需拒绝", loader.contains("manifest.apiVersion > PLUGIN_API_VERSION"))
        assertTrue("加载前强制 dex 只读", loader.contains("ensureDexReadOnly(dexFile)"))
        assertTrue("SecurityException 兜底重试", loader.contains("catch (e: SecurityException)"))
        assertTrue("失败文案带 cause 链", loader.contains("caused by") && loader.contains("describeThrowable(t)"))
        val proguard = listOf("proguard-rules.pro", "app/proguard-rules.pro", "native/app/proguard-rules.pro")
            .map(::File).firstOrNull { it.isFile }?.readText() ?: error("找不到 proguard-rules.pro")
        assertTrue("宿主 R8 需 keep 插件入口接口", proguard.contains("-keep class com.nonvioce.cal.plugin.PluginEntry"))
        assertTrue("宿主 R8 需 keep PluginHost", proguard.contains("-keep interface com.nonvioce.cal.plugin.PluginHost"))
        assertTrue("批次 75 需保留 Kotlin stdlib 原名", proguard.contains("-keep class kotlin.** { *; }"))
        assertTrue("批次 75 需保留 Material 公共 API 原名", proguard.contains("-keep class com.google.android.material.**"))
        assertTrue("批次 75 需保留 AppCompat 公共 API 原名", proguard.contains("-keep class androidx.appcompat.**"))
        val runtimeCheck = listOf(
            "../scripts/check_plugin_runtime.py",
            "../../native/scripts/check_plugin_runtime.py",
            "scripts/check_plugin_runtime.py",
            "native/scripts/check_plugin_runtime.py",
            "../../scripts/check_plugin_runtime.py",
        )
            .map(::File).firstOrNull { it.isFile }?.readText() ?: error("缺少 check_plugin_runtime.py")
        assertTrue("CI 校验脚本需检查 kotlin CollectionsKt", runtimeCheck.contains("kotlin/collections/CollectionsKt"))
        assertTrue("CI 校验脚本需检查 MaterialSwitch", runtimeCheck.contains("com/google/android/material/materialswitch/MaterialSwitch"))
    }

    @Test
    fun describeThrowableIncludesCauseChain() {
        val root = SecurityException("Writable dex file not allowed")
        val mid = IllegalStateException("dex open failed", root)
        val top = ClassNotFoundException("com.nonvioce.cal.mathplugin.MathToolsPlugin", mid)
        val text = PluginLoader.describeThrowable(top)
        assertTrue(text.startsWith("ClassNotFoundException：com.nonvioce.cal.mathplugin.MathToolsPlugin"))
        assertTrue(text.contains("← caused by IllegalStateException：dex open failed"))
        assertTrue(text.contains("← caused by SecurityException：Writable dex file not allowed"))
        assertEquals("RuntimeException：only", PluginLoader.describeThrowable(RuntimeException("only")))
    }

    private fun findMainSource(relative: String): String {
        val candidates = listOf(
            File("src/main/$relative"),
            File("app/src/main/$relative"),
            File("native/app/src/main/$relative"),
        )
        return candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到源文件 $relative")
    }
}
