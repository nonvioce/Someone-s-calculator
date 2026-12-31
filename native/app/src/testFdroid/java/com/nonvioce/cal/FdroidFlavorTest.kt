package com.nonvioce.cal

import com.nonvioce.cal.plugin.PluginInstallException
import com.nonvioce.cal.plugin.PluginManager
import com.nonvioce.cal.plugin.PluginStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 批次 99：只在 **fdroid** 变体下运行的守卫测试。
 *
 * F-Droid 的 Inclusion Policy 明确软件不应下载额外的可执行二进制文件，
 * 而插件是下载后交给 InMemoryDexClassLoader 执行的 dex。本变体必须：
 * 不安装插件（含本地导入）、不加载插件、不做自更新。
 */
class FdroidFlavorTest {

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

    @Test
    fun buildConfigMarksFdroidFlavor() {
        assertTrue("本测试只在 fdroid 变体下有意义", BuildConfig.FDROID)
    }

    @Test
    fun pluginInstallIsRejectedOnEveryPath() {
        val root = Files.createTempDirectory("fdroid-install").toFile()
        try {
            val pluginsDir = File(root, "plugins")
            val manager = PluginManager(pluginsDir, MemoryStateStore())
            val zip = validZip(File(root, "sample.zip"))

            assertTrue(
                "本地 zip 安装必须被拒绝",
                runCatching { manager.install(zip) }.exceptionOrNull() is PluginInstallException,
            )
            assertTrue(
                "流式安装必须被拒绝",
                runCatching { zip.inputStream().use { manager.installFromStream(it) } }
                    .exceptionOrNull() is PluginInstallException,
            )
            assertTrue(
                "URL 安装必须被拒绝",
                runCatching { manager.installFromUrl("https://example.com/a.zip") }
                    .exceptionOrNull() is PluginInstallException,
            )
            assertFalse("启用必须失败", manager.setEnabled("calc.sample", true))
            assertFalse("卸载必须失败", manager.uninstall("calc.sample"))
            assertTrue("已安装列表必须为空", manager.listInstalled().isEmpty())
            assertTrue("不得留下任何目录", pluginsDir.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pluginRegistriesStayEmpty() {
        val root = Files.createTempDirectory("fdroid-empty").toFile()
        try {
            val manager = PluginManager(File(root, "plugins"), MemoryStateStore())
            assertTrue(manager.toolPages().isEmpty())
            assertTrue(manager.consoleCommands().isEmpty())
            assertTrue(manager.themes().isEmpty())
            assertEquals(null, manager.findConsoleCommand("mcp"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun updateCheckNeverTouchesNetwork() {
        val err = runCatching { UpdateClient.fetchReleases() }.exceptionOrNull()
        assertTrue("F-Droid 版不得联网查更新：$err", err is IOException)
    }
}
