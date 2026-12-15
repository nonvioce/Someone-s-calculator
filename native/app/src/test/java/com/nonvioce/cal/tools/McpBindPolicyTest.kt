package com.nonvioce.cal.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetAddress

/** 批次 9a：MCP 仅本机（老板 2026-12-15 决定）。 */
class McpBindPolicyTest {

    @Test
    fun bindAddressIsLoopbackOnly() {
        assertEquals("127.0.0.1", McpBindPolicy.BIND_ADDRESS)
        assertTrue(InetAddress.getByName(McpBindPolicy.BIND_ADDRESS).isLoopbackAddress)
        assertFalse(McpBindPolicy.BIND_ADDRESS == "0.0.0.0")
    }

    @Test
    fun corsOriginOnlyAllowsLocalOrigins() {
        assertEquals("http://localhost:8734", McpBindPolicy.corsOrigin("http://localhost:8734"))
        assertEquals("http://127.0.0.1:8734", McpBindPolicy.corsOrigin("http://127.0.0.1:8734"))
        assertEquals("https://[::1]:9000", McpBindPolicy.corsOrigin("https://[::1]:9000"))
        assertNull(McpBindPolicy.corsOrigin(null))
        assertNull(McpBindPolicy.corsOrigin(""))
        assertNull(McpBindPolicy.corsOrigin("null"))
        assertNull(McpBindPolicy.corsOrigin("*"))
        assertNull(McpBindPolicy.corsOrigin("http://192.168.1.10:8734"))
        assertNull(McpBindPolicy.corsOrigin("https://evil.example.com"))
        assertNull(McpBindPolicy.corsOrigin("file:///etc/passwd"))
        assertNull(McpBindPolicy.corsOrigin("http://127.0.0.1.evil.com/"))
    }

    @Test
    fun serverSourceBindsLoopbackAndNoWildcardCors() {
        val sourceFile = candidateJavaFiles("McpServer.kt").firstOrNull()
            ?: error("找不到 McpServer.kt")
        val src = sourceFile.readText()
        assertTrue("McpServer 必须绑定 McpBindPolicy.BIND_ADDRESS", src.contains("NanoHTTPD(McpBindPolicy.BIND_ADDRESS, port)"))
        assertFalse("不能再下发 Access-Control-Allow-Origin: *", src.contains("\"Access-Control-Allow-Origin\", \"*\""))
    }

    private fun candidateJavaFiles(name: String): List<File> = listOf(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    ).map { File(it) }.filter { it.isFile }
}
