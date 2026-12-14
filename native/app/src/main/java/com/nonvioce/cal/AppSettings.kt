package com.nonvioce.cal

import android.content.Context
import android.content.SharedPreferences

/**
 * 全局设置（批次 6），对照 Dart `lib/settings.dart` 的 AppSettings。
 *
 * Dart 实际只有三项设置：
 *  1. `mcpPort`      默认 8734，范围 1024..65535；
 *  2. `approxDigits` 默认 10，范围 0..15（计算器与工具页的「近似」都用这个位数）；
 *  3. `eInk`         默认 false（颜色换灰阶、关动画）。
 * （Dart 没有「角度/弧度」设置项，也没有把「精确/近似」放进设置面板：
 * 「精确/近似」是主界面菜单的瞬时模式开关，原生保持该菜单项与相同 prefs 键。）
 *
 * 持久化沿用原生已有的 `SharedPreferences("settings")`；键名与 Dart
 * `settings.json` 的字段名保持一致，方便后续互导。读写都做范围校验：
 * 存档里的非法值直接回落到默认值，绝不把坏数据带到界面。
 */
object AppSettings {

    const val PREFS = "settings"
    const val KEY_MCP_PORT = "mcpPort"
    const val KEY_APPROX_DIGITS = "approxDigits"
    const val KEY_EINK = "eInk"
    const val KEY_APPROXIMATE = "approximate"

    const val DEFAULT_MCP_PORT = 8734
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535

    const val DEFAULT_APPROX_DIGITS = 10
    const val MIN_DIGITS = 0
    const val MAX_DIGITS = 15

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isValidPort(port: Int): Boolean = port in MIN_PORT..MAX_PORT

    fun isValidDigits(digits: Int): Boolean = digits in MIN_DIGITS..MAX_DIGITS

    fun mcpPort(context: Context): Int {
        val p = prefs(context).getInt(KEY_MCP_PORT, DEFAULT_MCP_PORT)
        return if (isValidPort(p)) p else DEFAULT_MCP_PORT
    }

    fun setMcpPort(context: Context, port: Int) {
        if (!isValidPort(port)) return
        prefs(context).edit().putInt(KEY_MCP_PORT, port).apply()
    }

    fun approxDigits(context: Context): Int {
        val d = prefs(context).getInt(KEY_APPROX_DIGITS, DEFAULT_APPROX_DIGITS)
        return if (isValidDigits(d)) d else DEFAULT_APPROX_DIGITS
    }

    fun setApproxDigits(context: Context, digits: Int) {
        if (!isValidDigits(digits)) return
        prefs(context).edit().putInt(KEY_APPROX_DIGITS, digits).apply()
    }

    fun eInk(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EINK, false)

    fun setEInk(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_EINK, on).apply()
    }
}
