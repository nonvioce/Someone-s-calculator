package com.nonvioce.cal.plugin

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.View
import com.nonvioce.cal.ui.MathFormulaView
import dalvik.system.DexClassLoader
import dalvik.system.InMemoryDexClassLoader
import java.io.File
import java.nio.ByteBuffer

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
    private val themes = mutableListOf<PluginTheme>()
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

    /** 批次 86（API 3）：登记主题；id 必须合法且同一插件内不重复。 */
    override fun registerTheme(theme: PluginTheme) {
        if (!PluginTheme.isValidId(theme.id)) {
            throw IllegalArgumentException("主题 id 非法：" + theme.id)
        }
        if (theme.name.isBlank()) {
            throw IllegalArgumentException("主题名称不能为空")
        }
        if (themes.any { it.id == theme.id }) {
            throw IllegalArgumentException("重复的主题 id：" + theme.id)
        }
        themes.add(theme)
    }

    override fun evaluate(expr: String): String = evaluator(expr)

    /** 批次 79（API 2）：插件公式行复用宿主 TexView 渲染（见 [MathFormulaView]）。 */
    override fun createFormulaView(
        context: Context,
        tex: String,
        plainText: String,
        fontSizeSp: Float,
    ): View = MathFormulaView.create(context, tex, plainText, fontSizeSp)

    /** 批次 79（API 2）：读宿主设置里的近似位数（默认 10，范围 0..15）。 */
    override fun approxDigits(): Int = com.nonvioce.cal.AppSettings.approxDigits(context)

    /**
     * 批次 79（API 2）/ 批次 86：宿主当前主题是否为灰阶 E-Ink 风格。
     * E-Ink 主题改由主题插件提供后，改为读取生效主题 palette.monochrome。
     */
    override fun isEInk(): Boolean = com.nonvioce.cal.AppThemes.isMonochrome(context)

    fun toolPages(): List<PluginToolPage> = pages.toList()

    fun consoleCommands(): List<PluginConsoleCommand> = commands.toList()

    fun themes(): List<PluginTheme> = themes.toList()
}

/**
 * 加载插件入口 `manifest.entry`。
 *
 *  · API 26+：把 `classes.dex` 读入 direct [ByteBuffer] 交给 [InMemoryDexClassLoader]，
 *    不经过文件路径与「可写 dex」检查，规避 Android 14/16 上 DexClassLoader 从文件加载
 *    dex 被拒后 Class.forName 抛 ClassNotFoundException 的问题；
 *  · API 24/25：回退 [DexClassLoader]（保留 dex 只读兜底与 SecurityException 重试）；
 *  · 任何 Throwable（含 LinkageError / 插件构造函数崩溃）都被兜住并转成
 *    [PluginLoadResult.Failed]，文案带完整 cause 链，不允许插件拖垮宿主。
 */
object PluginLoader {
    private const val TAG = "PluginLoader"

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
            // InMemoryDexClassLoader 不读文件路径，但保留只读兜底（也服务 API 24/25 回退）。
            if (!PluginInstaller.ensureDexReadOnly(dexFile)) {
                return PluginLoadResult.Failed(
                    "无法将 ${PluginInstaller.DEX_NAME} 设为只读（Android 14+ 禁止加载可写 dex）",
                )
            }
            val parent = PluginLoader::class.java.classLoader
            val loader: ClassLoader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val bytes = dexFile.readBytes()
                if (bytes.isEmpty()) {
                    return PluginLoadResult.Failed("插件 classes.dex 为空")
                }
                val buffer = ByteBuffer.allocateDirect(bytes.size)
                buffer.put(bytes)
                buffer.flip()
                InMemoryDexClassLoader(buffer, parent)
            } else {
                val cacheDir = File(dexCacheRoot, manifest.id)
                if (!cacheDir.exists() && !cacheDir.mkdirs()) {
                    return PluginLoadResult.Failed("无法创建插件 dex 缓存目录")
                }
                try {
                    DexClassLoader(dexFile.absolutePath, cacheDir.absolutePath, null, parent)
                } catch (e: SecurityException) {
                    // 兜底：若仍被判定可写，强制只读后重试一次。
                    PluginInstaller.ensureDexReadOnly(dexFile)
                    DexClassLoader(dexFile.absolutePath, cacheDir.absolutePath, null, parent)
                }
            }
            val clazz = Class.forName(manifest.entry, true, loader)
            if (!PluginEntry::class.java.isAssignableFrom(clazz)) {
                return PluginLoadResult.Failed("入口类未实现 PluginEntry：${manifest.entry}")
            }
            val entry = clazz.getDeclaredConstructor().newInstance() as PluginEntry
            val host = PluginHostImpl(context, manifest.id, evaluator)
            entry.onCreate(host)
            Log.i(TAG, "插件加载成功：${manifest.id} entry=${manifest.entry}")
            PluginLoadResult.Ok(entry, host)
        } catch (t: Throwable) {
            val detail = describeThrowable(t)
            Log.e(TAG, "插件加载失败：${manifest.id} entry=${manifest.entry}：$detail", t)
            PluginLoadResult.Failed("插件加载失败：$detail")
        }
    }

    /** 把异常类名 + message 及 cause 链拼成一行（最多 6 层，防循环引用）。 */
    internal fun describeThrowable(t: Throwable): String {
        val sb = StringBuilder()
        val seen = mutableSetOf<Throwable>()
        var current: Throwable? = t
        var depth = 0
        while (current != null && depth < 6 && seen.add(current)) {
            if (sb.isNotEmpty()) sb.append(" ← caused by ")
            sb.append(current.javaClass.simpleName)
            val message = current.message?.takeIf { it.isNotBlank() }
            if (message != null) sb.append("：").append(message)
            current = current.cause
            depth++
        }
        return sb.toString()
    }
}
