package com.nonvioce.cal.plugin

import android.content.Context
import android.content.SharedPreferences
import com.nonvioce.cal.SymjaEngine
import java.io.File

/** 插件启用状态/加载错误的持久化抽象（Android 实现走 SharedPreferences）。 */
interface PluginStateStore {
    fun isEnabled(id: String): Boolean
    fun setEnabled(id: String, enabled: Boolean)
    fun getError(id: String): String?
    fun setError(id: String, error: String?)
    fun remove(id: String)
}

/** SharedPreferences 实现：键 `enabled.<id>` / `error.<id>`，卸载时一并清除。 */
class SharedPrefsPluginStateStore(private val prefs: SharedPreferences) : PluginStateStore {
    override fun isEnabled(id: String): Boolean = prefs.getBoolean(enabledKey(id), true)

    override fun setEnabled(id: String, enabled: Boolean) {
        prefs.edit().putBoolean(enabledKey(id), enabled).apply()
    }

    override fun getError(id: String): String? = prefs.getString(errorKey(id), null)

    override fun setError(id: String, error: String?) {
        val editor = prefs.edit()
        if (error == null) editor.remove(errorKey(id)) else editor.putString(errorKey(id), error)
        editor.apply()
    }

    override fun remove(id: String) {
        prefs.edit().remove(enabledKey(id)).remove(errorKey(id)).apply()
    }

    private fun enabledKey(id: String) = "enabled.$id"
    private fun errorKey(id: String) = "error.$id"
}

/** 插件注册的主题：来源插件 id + 主题定义（批次 86，API 3）。 */
data class RegisteredTheme(val pluginId: String, val theme: PluginTheme) {
    /** 持久化到宿主设置里的主题选择值：`plugin:<pluginId>:<themeId>`。 */
    val storageValue: String get() = com.nonvioce.cal.AppSettings.pluginThemeValue(pluginId, theme.id)
}

/** 已安装插件视图状态（enabled/error 来自持久化状态，loaded 表示本次进程已成功加载）。 */
data class InstalledPlugin(
    val manifest: PluginManifest,
    val dir: File,
    val enabled: Boolean,
    val error: String?,
    val loaded: Boolean,
)

/**
 * 插件管理器：扫描 `filesDir/plugins/<id>/`、安装/卸载、启用/禁用持久化、
 * 加载启用插件并汇总注册的工具页/控制台命令。
 *
 * 核心类不依赖单例，便于 JVM 单测以临时目录 + 内存状态存储构造；
 * Android 侧通过 [get] / [loadOnStartup] 使用进程单例。
 */
class PluginManager(
    val pluginsDir: File,
    private val stateStore: PluginStateStore,
) {
    private val lock = Any()
    private val pages = linkedMapOf<Pair<String, String>, PluginToolPage>()
    private val commands = linkedMapOf<String, PluginConsoleCommand>()
    private val themes = linkedMapOf<Pair<String, String>, RegisteredTheme>()
    private val loadedIds = mutableSetOf<String>()
    private var appContext: Context? = null
    private var dexCacheRoot: File? = null
    private var evaluator: ((String) -> String)? = null

    @Volatile private var loadedOnce = false
    @Volatile private var loading = false

    /** 扫描已安装插件（忽略 `.` 开头的暂存目录与 manifest 损坏的目录）。 */
    fun listInstalled(): List<InstalledPlugin> {
        val dirs = pluginsDir.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedBy { it.name }
            ?: emptyList()
        return dirs.mapNotNull { dir ->
            val manifestFile = File(dir, PluginInstaller.MANIFEST_NAME)
            if (!manifestFile.isFile) return@mapNotNull null
            val manifest = try {
                PluginManifest.parseFile(manifestFile)
            } catch (e: Exception) {
                return@mapNotNull null
            }
            if (manifest.id != dir.name) return@mapNotNull null
            val loaded = synchronized(lock) { manifest.id in loadedIds }
            InstalledPlugin(
                manifest = manifest,
                dir = dir,
                enabled = stateStore.isEnabled(manifest.id),
                error = stateStore.getError(manifest.id),
                loaded = loaded,
            )
        }
    }

    /** 安装/更新本地 zip，成功后默认启用并清空错误。 */
    fun install(zipFile: File, expectedSha256: String? = null): InstalledPlugin {
        val manifest = PluginInstaller.install(zipFile, pluginsDir, expectedSha256)
        stateStore.setEnabled(manifest.id, true)
        stateStore.setError(manifest.id, null)
        synchronized(lock) { unregisterLocked(manifest.id) }
        return InstalledPlugin(
            manifest = manifest,
            dir = File(pluginsDir, manifest.id),
            enabled = true,
            error = null,
            loaded = false,
        )
    }

    /** 下载 URL 指向的插件 zip 并安装；临时包在完成后删除。 */
    fun installFromUrl(url: String, expectedSha256: String? = null): InstalledPlugin {
        if (!pluginsDir.exists() && !pluginsDir.mkdirs()) {
            throw PluginInstallException("无法创建插件目录")
        }
        val tmp = File(pluginsDir, ".download-${System.nanoTime()}.zip")
        try {
            PluginInstaller.download(url, tmp)
            return install(tmp, expectedSha256)
        } finally {
            tmp.delete()
        }
    }

    /** 启用/禁用插件；禁用立即注销其工具页与控制台命令。未安装返回 false。 */
    fun setEnabled(id: String, enabled: Boolean): Boolean {
        if (!PluginManifest.isValidId(id)) return false
        val installed = listInstalled().firstOrNull { it.manifest.id == id } ?: return false
        stateStore.setEnabled(id, enabled)
        if (!enabled) {
            synchronized(lock) {
                unregisterLocked(id)
                loadedIds.remove(id)
            }
            stateStore.setError(id, null)
        } else {
            stateStore.setError(id, null)
            val context = appContext
            if (context != null) {
                synchronized(lock) { loadPluginLocked(installed, context) }
            }
        }
        return true
    }

    /** 卸载插件：删除目录、清理持久化状态并注销运行时注册。 */
    fun uninstall(id: String): Boolean {
        if (!PluginManifest.isValidId(id)) return false
        val deleted = PluginInstaller.uninstall(pluginsDir, id)
        if (!deleted) return false
        synchronized(lock) { unregisterLocked(id) }
        stateStore.remove(id)
        return true
    }

    /**
     * 重新加载全部 enabled 插件；单个插件加载失败只把错误写进状态，不影响其它插件与宿主。
     * 应在后台线程或进入插件管理页时调用。
     */
    fun loadEnabledPlugins(
        context: Context,
        dexCacheDir: File,
        evaluator: (String) -> String,
    ) {
        val appContext = context.applicationContext ?: context
        synchronized(lock) {
            this.appContext = appContext
            this.dexCacheRoot = dexCacheDir
            this.evaluator = evaluator
            // 加载期间插件若回调 isEInk() 会再次进入主题解析，这里用 loading 标记防止重入；
            // loadedOnce 在加载结束后才置位，其它线程的 ensureLoaded() 会阻塞在锁上等加载完成。
            loading = true
            try {
                pages.clear()
                commands.clear()
                themes.clear()
                loadedIds.clear()
                for (plugin in listInstalled()) {
                    if (!plugin.enabled) continue
                    loadPluginLocked(plugin, appContext)
                }
            } finally {
                loading = false
                loadedOnce = true
            }
        }
    }

    /**
     * 若此前还没加载过启用插件，则同步加载一次。
     * 主题解析等只读场景用：冷启动后台线程尚未加载完时，界面也要能立即看到当前主题。
     */
    fun ensureLoaded() {
        if (loadedOnce || loading) return
        val context = appContext ?: return
        synchronized(lock) {
            if (loadedOnce || loading) return
            val cacheDir = dexCacheRoot ?: File(context.codeCacheDir, "plugin_dex")
            loadEnabledPlugins(context, cacheDir) { expr -> SymjaEngine.evaluateSync(expr) }
        }
    }

    private fun loadPluginLocked(plugin: InstalledPlugin, context: Context) {
        val id = plugin.manifest.id
        val cacheRoot = dexCacheRoot ?: File(context.codeCacheDir, "plugin_dex")
        val eval: (String) -> String = { expr -> evaluator?.invoke(expr) ?: "" }
        val result = PluginLoader.load(plugin.dir, plugin.manifest, context, cacheRoot, eval)
        when (result) {
            is PluginLoadResult.Ok -> {
                registerLocked(id, result.host)
                loadedIds.add(id)
                stateStore.setError(id, null)
            }
            is PluginLoadResult.Failed -> {
                unregisterLocked(id)
                loadedIds.remove(id)
                stateStore.setError(id, result.message)
            }
        }
    }

    private fun registerLocked(pluginId: String, host: PluginHostImpl) {
        unregisterLocked(pluginId)
        for (page in host.toolPages()) {
            pages[pluginId to page.id] = page
        }
        for (command in host.consoleCommands()) {
            if (!commands.containsKey(command.name)) {
                commands[command.name] = command
            }
        }
        for (theme in host.themes()) {
            themes[pluginId to theme.id] = RegisteredTheme(pluginId, theme)
        }
    }

    private fun unregisterLocked(pluginId: String) {
        pages.keys.removeAll { it.first == pluginId }
        commands.entries.removeAll { it.value.pluginId == pluginId }
        themes.keys.removeAll { it.first == pluginId }
        loadedIds.remove(pluginId)
    }

    fun toolPages(): List<PluginToolPage> = synchronized(lock) { pages.values.toList() }

    fun findToolPage(pluginId: String, toolId: String): PluginToolPage? =
        synchronized(lock) { pages[pluginId to toolId] }

    fun consoleCommands(): List<PluginConsoleCommand> =
        synchronized(lock) { commands.values.toList() }

    fun findConsoleCommand(name: String): PluginConsoleCommand? =
        synchronized(lock) { commands[name.trim().lowercase()] }

    fun isLoaded(id: String): Boolean = synchronized(lock) { id in loadedIds }

    /** 已注册的插件主题（只有启用且加载成功的插件才有）。 */
    fun themes(): List<RegisteredTheme> = synchronized(lock) { themes.values.toList() }

    fun findTheme(pluginId: String, themeId: String): RegisteredTheme? =
        synchronized(lock) { themes[pluginId to themeId] }

    /** 按主题 id 找第一个已注册主题（旧版存储值 "eink" 迁移用）。 */
    fun findThemeById(themeId: String): RegisteredTheme? =
        synchronized(lock) { themes.values.firstOrNull { it.theme.id == themeId } }

    companion object {
        private const val PREFS_NAME = "plugins"
        @Volatile private var instance: PluginManager? = null

        fun get(context: Context): PluginManager {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: create(context.applicationContext ?: context).also { instance = it }
            }
        }

        private fun create(context: Context): PluginManager {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val manager = PluginManager(
                File(context.filesDir, "plugins"),
                SharedPrefsPluginStateStore(prefs),
            )
            manager.appContext = context
            manager.dexCacheRoot = File(context.codeCacheDir, "plugin_dex")
            manager.evaluator = { expr -> SymjaEngine.evaluateSync(expr) }
            return manager
        }

        /** 加载全部启用插件（单例）；启动时建议在后台线程调用，避免插件初始化阻塞主线程。 */
        fun loadOnStartup(context: Context): PluginManager {
            val appContext = context.applicationContext ?: context
            val manager = get(appContext)
            manager.loadEnabledPlugins(appContext, File(appContext.codeCacheDir, "plugin_dex")) { expr ->
                SymjaEngine.evaluateSync(expr)
            }
            return manager
        }

        /** 查插件主题；必要时先同步加载一次启用插件。找不到返回 null。 */
        fun findTheme(context: Context, pluginId: String, themeId: String): RegisteredTheme? {
            val manager = get(context.applicationContext ?: context)
            manager.ensureLoaded()
            return manager.findTheme(pluginId, themeId)
        }

        /** 按主题 id 查已注册主题（旧版 "eink" 存储值迁移用）；必要时先同步加载一次启用插件。 */
        fun findThemeById(context: Context, themeId: String): RegisteredTheme? {
            val manager = get(context.applicationContext ?: context)
            manager.ensureLoaded()
            return manager.findThemeById(themeId)
        }

        /** 当前已注册的全部插件主题（设置页主题单选列表用）。 */
        fun registeredThemes(context: Context): List<RegisteredTheme> {
            val manager = get(context.applicationContext ?: context)
            manager.ensureLoaded()
            return manager.themes()
        }

        /** 仅测试用：清空进程单例。 */
        fun resetForTests() {
            instance = null
        }
    }
}
