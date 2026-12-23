package com.nonvioce.cal.plugin

import android.content.Context
import android.view.View
import dalvik.system.DexClassLoader
import java.io.File

/** 插件加载结果。 */
sealed class PluginLoadResult {
    data class Ok(val entry: PluginEntry, val host: PluginHostImpl) : PluginLoadResult()
    data class Failed(val message: String) : PluginLoadResult()
}

/** 宿主注入给插件的 [PluginHost] 实现，收集本插件注册的工具页与控制台命令。 */
class PluginHostImpl(
    override val context: Context,
    private val pluginId: String,
    private val evaluator: (String) -> String,
) : PluginHost {
    private val pages = mutableListOf<PluginToolPage>()
    private val commands = mutableListOf<PluginConsoleCommand>()
    private val commandName = Regex("^[a-z][a-z0-9_-]{0,31}$")

    override fun registerToolPage(
        id: String,
        name: String,
        description: String,
        factory: (Context) -> View,
    ) {
        if (id.isBlank() || name.isBlank()) {
            throw IllegalArgumentException("工具页 id/名称不能为空")
        }
        if (pages.any { it.id == id }) {
            throw IllegalArgumentException("重复的工具页 id：$id")
        }
        pages.add(PluginToolPage(pluginId, id, name, description, factory))
    }

    override fun registerConsoleCommand(name: String, help: String, handler: (String) -> String) {
        val normalized = name.trim().lowercase()
        if (!commandName.matches(normalized)) {
            throw IllegalArgumentException("控制台命令名非法：$name")
        }
        if (commands.any { it.name == normalized }) {
            throw IllegalArgumentException("重复的控制台命令：$normalized")
        }
        commands.add(PluginConsoleCommand(pluginId, normalized, help, handler))
    }

    override fun evaluate(expr: String): String = evaluator(expr)

    fun toolPages(): List<PluginToolPage> = pages.toList()

    fun consoleCommands(): List<PluginConsoleCommand> = commands.toList()
}

/**
 * 用 [DexClassLoader] 从 `filesDir/plugins/<id>/classes.dex` 加载插件入口。
 * 任何 Throwable（含 LinkageError / 插件构造函数崩溃）都被兜住并转成 [PluginLoadResult.Failed]，
 * 不允许插件拖垮宿主。
 */
object PluginLoader {

    fun load(
        pluginDir: File,
        manifest: PluginManifest,
        context: Context,
        dexCacheRoot: File,
        evaluator: (String) -> String,
    ): PluginLoadResult {
        return try {
            if (manifest.apiVersion > PLUGIN_API_VERSION) {
                return PluginLoadResult.Failed(
                    "插件需要 API ${manifest.apiVersion}，当前宿主仅支持 $PLUGIN_API_VERSION",
                )
            }
            val dexFile = File(pluginDir, PluginInstaller.DEX_NAME)
            if (!dexFile.isFile || dexFile.length() == 0L) {
                return PluginLoadResult.Failed("插件缺少 classes.dex")
            }
            // Android 14+ 禁止 DexClassLoader 加载可写 dex：老安装/升级后在此强制只读。
            if (!PluginInstaller.ensureDexReadOnly(dexFile)) {
                return PluginLoadResult.Failed(
                    "无法将 ${PluginInstaller.DEX_NAME} 设为只读（Android 14+ 禁止加载可写 dex）",
                )
            }
            val cacheDir = File(dexCacheRoot, manifest.id)
            if (!cacheDir.exists() && !cacheDir.mkdirs()) {
                return PluginLoadResult.Failed("无法创建插件 dex 缓存目录")
            }
            val loader = try {
                DexClassLoader(
                    dexFile.absolutePath,
                    cacheDir.absolutePath,
                    null,
                    PluginLoader::class.java.classLoader,
                )
            } catch (e: SecurityException) {
                // 兜底：若仍被判定可写，强制只读后重试一次。
                PluginInstaller.ensureDexReadOnly(dexFile)
                DexClassLoader(
                    dexFile.absolutePath,
                    cacheDir.absolutePath,
                    null,
                    PluginLoader::class.java.classLoader,
                )
            }
            val clazz = Class.forName(manifest.entry, true, loader)
            if (!PluginEntry::class.java.isAssignableFrom(clazz)) {
                return PluginLoadResult.Failed("入口类未实现 PluginEntry：${manifest.entry}")
            }
            val entry = clazz.getDeclaredConstructor().newInstance() as PluginEntry
            val host = PluginHostImpl(context, manifest.id, evaluator)
            entry.onCreate(host)
            PluginLoadResult.Ok(entry, host)
        } catch (t: Throwable) {
            val detail = t.message?.takeIf { it.isNotBlank() }
            PluginLoadResult.Failed(
                "插件加载失败：${t.javaClass.simpleName}" + (detail?.let { "：$it" } ?: ""),
            )
        }
    }
}
