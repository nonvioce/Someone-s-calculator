package com.nonvioce.cal.tools

import java.io.InputStream

/** POST 请求体框架判定结果（纯 JVM，便于单测覆盖所有 Content-Length 边界）。 */
enum class McpBodyDecision {
    /** 合法定长请求体，按 [McpBodyPlan.length] 读满。 */
    READ,

    /** 缺少/非法 Content-Length（或 unsupported chunked）：回 411 并关连接。 */
    LENGTH_REQUIRED,

    /** 超过 1 MiB 上限：回 413 并关连接（不尝试排空超大请求体）。 */
    PAYLOAD_TOO_LARGE,
}

data class McpBodyPlan(
    val decision: McpBodyDecision,
    val length: Int = 0,
)

/**
 * MCP HTTP 请求体分帧规则（批次 29）：
 *  · Content-Length 必填且为十进制非负整数，否则 411 Length Required；
 *  · 超过 [MAX_BODY_BYTES] 回 413 Payload Too Large；
 *  · 合法长度必须精确读满，读到提前 EOF 视为坏请求（调用方回 -32700 并关连接）。
 *
 * 读取严格按 Content-Length 的字节数，不等待 EOF —— keep-alive 连接上等待 EOF
 * 会把线程挂到对端关闭为止。
 */
object McpHttpFraming {
    const val MAX_BODY_BYTES = 1024 * 1024

    fun plan(contentLength: String?, transferEncoding: String? = null): McpBodyPlan {
        // NanoHTTPD 2.3.1 不解码 chunked request body；声明 TE 时无法定界，按缺长度处理。
        if (!transferEncoding.isNullOrBlank()) {
            return McpBodyPlan(McpBodyDecision.LENGTH_REQUIRED)
        }
        val raw = contentLength?.trim()
        if (raw.isNullOrEmpty()) return McpBodyPlan(McpBodyDecision.LENGTH_REQUIRED)
        // 只接受纯十进制数字，拒绝 "+5" / "1_0" / 小数等宽松解析。
        if (raw.any { it !in '0'..'9' }) return McpBodyPlan(McpBodyDecision.LENGTH_REQUIRED)
        // 纯数字但超出 Long 范围：必然是超限请求体，按 413 处理。
        val len = raw.toLongOrNull() ?: return McpBodyPlan(McpBodyDecision.PAYLOAD_TOO_LARGE)
        if (len > MAX_BODY_BYTES) return McpBodyPlan(McpBodyDecision.PAYLOAD_TOO_LARGE)
        return McpBodyPlan(McpBodyDecision.READ, len.toInt())
    }

    /** 精确读满 [length] 字节（不读多、不等 EOF）；返回实际读到的字节数。 */
    fun readFully(input: InputStream, length: Int): ByteArray? {
        val out = ByteArray(length)
        var total = 0
        while (total < length) {
            val n = input.read(out, total, length - total)
            if (n < 0) return null
            total += n
        }
        return out
    }

    /** 丢弃 [length] 字节请求体，保持 keep-alive 连接请求边界对齐。 */
    fun drain(input: InputStream, length: Int): Int {
        val buf = ByteArray(minOf(8192, maxOf(length, 1)))
        var total = 0
        while (total < length) {
            val n = input.read(buf, 0, minOf(buf.size, length - total))
            if (n < 0) break
            total += n
        }
        return total
    }
}
