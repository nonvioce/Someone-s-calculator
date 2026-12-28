package com.nonvioce.cal.mcpplugin

import java.net.Inet4Address
import java.net.NetworkInterface

/** 枚举本机可用的 MCP 连接地址（回环 + 各网卡 IPv4）。只依赖 java.net，JVM 单测可直接跑。 */
object McpNetwork {

    fun endpoints(port: Int): List<String> {
        val out = ArrayList<String>()
        if (port <= 0) return out
        out.add("http://127.0.0.1:$port/mcp")
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return out
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses) {
                    if (addr.isLoopbackAddress) continue
                    if (addr !is Inet4Address) continue
                    val host = addr.hostAddress ?: continue
                    val ep = "http://$host:$port/mcp"
                    if (ep !in out) out.add(ep)
                }
            }
        } catch (_: Throwable) {
            // 某些运行环境不允许枚举网卡：保留回环地址即可
        }
        return out
    }
}
