package com.nonvioce.cal

import com.nonvioce.cal.plugin.PluginInstallException
import com.nonvioce.cal.plugin.PluginInstaller
import com.nonvioce.cal.plugin.PluginManager
import com.nonvioce.cal.plugin.PluginStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 批次 97：插件管理页「导入本地 zip」。
 *
 * 重点是**最小权限**：走 SAF（ACTION_OPEN_DOCUMENT），只拿被选中那一个 URI 的只读一次性授权，
 * 不申请任何存储权限、不申请持久化授权；真正的边界是安装时对 zip 结构 / manifest / dex 的校验。
 */
class Batch97Test {

    private class MemoryStateStore : PluginStateStore {
        val enabled = mutableMapOf<String, Boolean>()
        val errors = mutableMapOf<String, String>()
        override fun isEnabled(id: String): Boolean = enabled[id] ?: true
        override fun setEnabled(id: String, enabled: Boolean) {
            this.enabled[id] = enabled
        }
        override fun getError(id: String): String? = errors[id]
        override fun setError(id: String, error: String?) {
            if (error == null) errors.remove(id) else errors[id] = error
        }
        override fun remove(id: String) {
            enabled.remove(id)
            errors.remove(id)
        }
    }

    private fun read(vararg candidates: String): String =
        candidates.map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到文件：${candidates.joinToString()}")

    private fun mainSource(name: String): String = read(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    )

    private fun validZip(file: File): File {
        val manifest = """{"id":"calc.sample","name":"示例插件","version":"1.0.0","apiVersion":1,""" +
            """"minAppVersion":"1.2.5","entry":"com.example.plugin.SampleEntry"}"""
        ZipOutputStream(file.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(byteArrayOf(0x64, 0x65, 0x78, 0x0a, 0x00, 0x01))
            zos.closeEntry()
        }
        return file
    }

    // ---------------------------------------------------------------- 限长拷贝

    @Test
    fun copyStreamToWritesAndEnforcesSizeCap() {
        val dir = Files.createTempDirectory("batch97-copy").toFile()
        try {
            val dest = File(dir, "a.zip")
            PluginInstaller.copyStreamTo(ByteArrayInputStream(ByteArray(10) { it.toByte() }), dest)
            assertEquals(10, dest.length())

            val tooBig = File(dir, "b.zip")
            val err = runCatching {
                PluginInstaller.copyStreamTo(ByteArrayInputStream(ByteArray(64)), tooBig, maxBytes = 8)
            }.exceptionOrNull()
            assertTrue("超限应抛 PluginInstallException：$err", err is PluginInstallException)
            assertFalse("超限后不得留下半成品", tooBig.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- 流式安装

    @Test
    fun installFromStreamInstallsAndCleansUpTempFile() {
        // 批次 99：F-Droid 版不含插件能力，这些用例只在 full 变体下有意义。
        org.junit.Assume.assumeFalse("F-Droid 版不含插件", com.nonvioce.cal.BuildConfig.FDROID)
        val root = Files.createTempDirectory("batch97-install").toFile()
        try {
            val pluginsDir = File(root, "plugins")
            val manager = PluginManager(pluginsDir, MemoryStateStore())
            val zip = validZip(File(root, "sample.zip"))

            val installed = zip.inputStream().use { manager.installFromStream(it) }
            assertEquals("calc.sample", installed.manifest.id)
            assertTrue(File(pluginsDir, "calc.sample/manifest.json").isFile)
            assertTrue("导入后应默认启用", installed.enabled)
            assertFalse(
                "临时包必须清理干净",
                pluginsDir.listFiles().orEmpty().any { it.name.startsWith(".import-") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun installFromStreamRejectsNonPluginFile() {
        val root = Files.createTempDirectory("batch97-bad").toFile()
        try {
            val pluginsDir = File(root, "plugins")
            val manager = PluginManager(pluginsDir, MemoryStateStore())
            val err = runCatching {
                ByteArrayInputStream("not a zip".toByteArray(Charsets.UTF_8)).use {
                    manager.installFromStream(it)
                }
            }.exceptionOrNull()
            assertTrue("非插件包必须被拒绝：$err", err is PluginInstallException)
            assertTrue(manager.listInstalled().isEmpty())
            assertFalse(
                "失败后不得留下临时包",
                pluginsDir.listFiles().orEmpty().any { it.name.startsWith(".import-") },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- 最小权限

    @Test
    fun localImportUsesSystemPickerWithoutStoragePermission() {
        val page = mainSource("PluginManagerActivity.kt")
        assertTrue("必须用 SAF 的 OpenDocument", page.contains("ActivityResultContracts.OpenDocument"))
        assertTrue("必须通过 registerForActivityResult", page.contains("registerForActivityResult("))
        assertTrue("只读打开 URI", page.contains("contentResolver.openInputStream(uri)"))
        assertTrue("走流式安装", page.contains("manager.installFromStream(input)"))
        assertTrue("导入前要有来源确认", page.contains("本地包没有索引提供的 sha256"))
        // 断言「调用」而不是「字面出现」：源码注释里会说明为什么不申请这些权限。
        assertFalse("不得调用持久化 URI 授权", page.contains("takePersistableUriPermission("))
        assertFalse(
            "页面不得请求运行时权限",
            page.contains("requestPermissions(") || page.contains("android.permission."),
        )

        val manifest = read(
            "src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml",
            "native/app/src/main/AndroidManifest.xml",
        )
        for (banned in listOf(
            "READ_EXTERNAL_STORAGE",
            "WRITE_EXTERNAL_STORAGE",
            "MANAGE_EXTERNAL_STORAGE",
            "READ_MEDIA_",
        )) {
            assertFalse("清单不得申请 $banned", manifest.contains(banned))
        }
    }
}
