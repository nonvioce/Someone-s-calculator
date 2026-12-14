package com.nonvioce.cal.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 图标资产校验（批次 3）：
 *  · adaptive（API 26+）+ monochrome（Android 13+）+ API 24–25 vector 回退齐全；
 *  · 全部是 vector，体积合计 < 20 KB；
 *  · 所有 XML 可解析，manifest 指向 @mipmap/ic_launcher；
 *  · aapt2 在 assembleDebug 中负责资源引用校验，这里补文件级校验。
 */
class IconAssetsTest {

    private fun resDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("native/app/src/main/res"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("找不到 res 目录：${File(".").absolutePath}")
    }

    @Test
    fun adaptiveMonochromeAndLegacyFallbackExist() {
        val res = resDir()
        val files = listOf(
            File(res, "mipmap-anydpi-v26/ic_launcher.xml"),
            File(res, "mipmap-anydpi/ic_launcher.xml"),
            File(res, "drawable/ic_launcher_background.xml"),
            File(res, "drawable/ic_launcher_foreground.xml"),
            File(res, "drawable/ic_launcher_monochrome.xml"),
            File(res, "values/colors.xml"),
        )
        var total = 0L
        for (f in files) {
            assertTrue("缺少图标文件：${f.path}", f.isFile)
            total += f.length()
        }
        assertTrue("图标整套应 < 20 KB，实际 $total 字节", total < 20 * 1024)
    }

    @Test
    fun adaptiveXmlReferencesAllLayers() {
        val res = resDir()
        val doc = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(File(res, "mipmap-anydpi-v26/ic_launcher.xml"))
        val root = doc.documentElement
        assertEquals("adaptive-icon", root.tagName)
        val children = root.childNodes
        val tags = mutableMapOf<String, String>()
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node is Element) {
                tags[node.tagName] = node.getAttribute("android:drawable")
            }
        }
        assertEquals("@drawable/ic_launcher_background", tags["background"])
        assertEquals("@drawable/ic_launcher_foreground", tags["foreground"])
        assertEquals("@drawable/ic_launcher_monochrome", tags["monochrome"])
    }

    @Test
    fun foregroundKeysFitSafeZone() {
        val res = resDir()
        val fg = File(res, "drawable/ic_launcher_foreground.xml").readText(Charsets.UTF_8)
        val monochrome = File(res, "drawable/ic_launcher_monochrome.xml").readText(Charsets.UTF_8)
        for (content in listOf(fg, monochrome)) {
            assertTrue(content.contains("viewportWidth=\"108\""))
            assertTrue(content.contains("viewportHeight=\"108\""))
            // 2×2 圆心 (40.6 / 67.4, 40.6 / 67.4)，半径 11：
            // 外接范围 29.6..78.4，完全落在 66/108 安全区（21..87）内。
            assertTrue(content.contains("M40.6,29.6a11,11"))
            assertTrue(content.contains("M67.4,56.4a11,11"))
            assertTrue(content.contains("strokeLineCap=\"round\""))
        }
        // 右下强调键必须反转（primary 底 + onPrimary 符号），其余浅键用 surface。
        assertTrue(fg.contains("@color/ic_launcher_primary"))
        assertTrue(fg.contains("@color/ic_launcher_on_primary"))
        assertTrue(fg.contains("@color/ic_launcher_surface"))
        assertTrue(fg.contains("@color/ic_launcher_on_surface"))
    }

    @Test
    fun manifestPointsToMipmapLauncher() {
        val res = resDir()
        val manifest = File(res, "../AndroidManifest.xml").canonicalFile
        assertTrue("manifest 不存在：${manifest.path}", manifest.isFile)
        val text = manifest.readText(Charsets.UTF_8)
        assertTrue(text.contains("android:icon=\"@mipmap/ic_launcher\""))
    }

    @Test
    fun legacyFallbackIsVectorWithRoundedSquare() {
        val res = resDir()
        val legacy = File(res, "mipmap-anydpi/ic_launcher.xml").readText(Charsets.UTF_8)
        assertNotNull(legacy)
        assertTrue(legacy.contains("<vector"))
        assertTrue(legacy.contains("21.6,0"))
        assertTrue(legacy.contains("@color/ic_launcher_primary"))
    }
}
