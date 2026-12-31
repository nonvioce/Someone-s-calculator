package com.nonvioce.cal.plugin

import android.content.Context
import android.content.SharedPreferences
import com.nonvioce.cal.BuildConfig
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

    /**
     * 批次 99：F-Droid 版不安装、不加载任何插件。
     *
     * F-Droid 的 Inclusion Policy 明确软件「不应下载额外的可执行二进制文件」，
     * 而插件正是下载后交给 InMemoryDexClassLoader 执行的 dex；本地导入同样是在执行
     * 非 F-Droid 构建的代码。所以该版本把插件能力整体关掉，而不是只关下载入口。
     */
    private val pluginsEnabled: Boolean get() = !BuildConfig.FDROID
    private val pages = linkedMapOf<Pair<String, String>, PluginToolPage>()
    // 批次 89：同名命令保留全部候选（按插件 id 排序），卸载/禁用后自动落到下一个。
    private val commands = linkedMapOf<String, MutableList<PluginConsoleCommand>>()
    private val themes = linkedMapOf<Pair<String, String>, RegisteredTheme>()
    private val loadedIds = mutableSetOf<String>()
    private var appContext: Context? = null
    private var dexCacheRoot: File? = null
    private var evaluator: ((String) -> String)? = null

    @Volatile private var loadedOnce = false
    @Volatile private var loading = false

    // 批次 91：锁外加载后，禁用 / 卸载 / 重新加载都可能与在途结果交错。
    // 每个插件记一个「最近一次加载请求」的代号，失效方推进代号，apply 时不一致就丢弃结果。
    private val loadTokens = HashMap<String, Long>()
    private var loadTokenSeq = 0L

    /** 扫描已安装插件（忽略 `.` 开头的暂存目录与 manifest 损坏的目录）。 */
    fun listInstalled(): List<InstalledPlugin> {
        if (!pluginsEnabled) return emptyList()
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
        if (!pluginsEnabled) throw PluginInstallException("F-Droid 版不支持安装插件")
        val manifest = PluginInstaller.install(zipFile, pluginsDir, expectedSha256)
        stateStore.setEnabled(manifest.id, true)
        stateStore.setError(manifest.id, null)
        val dir = File(pluginsDir, manifest.id)
        synchronized(lock) {
            invalidateLoadLocked(manifest.id)
            unregisterLocked(manifest.id)
        }
        // 批次 89：装完立即加载（原先要等下次进插件页 / 重启才注册，装完看不到工具页与命令）。
        val context = appContext
        if (context != null) {
            val fresh = InstalledPlugin(manifest, dir, enabled = true, error = null, loaded = false)
            loadPlugin(fresh, context)
        }
        return InstalledPlugin(
            manifest = manifest,
            dir = dir,
            enabled = true,
            error = stateStore.getError(manifest.id),
            loaded = synchronized(lock) { manifest.id in loadedIds },
        )
    }

    /**
     * 从输入流安装（批次 97：本地 zip 导入）。
     * 临时包写进插件目录（`.import-*`，扫描时会跳过），安装结束即删。
     */
    fun installFromStream(input: java.io.InputStream): InstalledPlugin {
        if (!pluginsEnabled) throw PluginInstallException("F-Droid 版不支持安装插件")
        if (!pluginsDir.exists() && !pluginsDir.mkdirs()) {
            throw PluginInstallException("无法创建插件目录")
        }
        val tmp = File(pluginsDir, ".import-${System.nanoTime()}.zip")
        try {
            PluginInstaller.copyStreamTo(input, tmp)
            return install(tmp, expectedSha256 = null)
        } finally {
            tmp.delete()
        }
    }

    /** 下载 URL 指向的插件 zip 并安装；临时包在完成后删除。 */
    fun installFromUrl(url: String, expectedSha256: String? = null): InstalledPlugin {
        if (!pluginsEnabled) throw PluginInstallException("F-Droid 版不支持安装插件")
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
        if (!pluginsEnabled) return false
        if (!PluginManifest.isValidId(id)) return false
        val installed = listInstalled().firstOrNull { it.manifest.id == id } ?: return false
        stateStore.setEnabled(id, enabled)
        if (!enabled) {
            synchronized(lock) {
                invalidateLoadLocked(id)
                unregisterLocked(id)
                loadedIds.remove(id)
            }
            stateStore.setError(id, null)
        } else {
            stateStore.setError(id, null)
            val context = appContext
            if (context != null) {
                loadPlugin(installed, context)
            }
        }
        return true
    }

    /** 卸载插件：删除目录、清理持久化状态并注销运行时注册。 */
    fun uninstall(id: String): Boolean {
        if (!pluginsEnabled) return false
        if (!PluginManifest.isValidId(id)) return false
        // 先让在途加载作废，再删目录：否则删除前完成的加载会把已卸载插件注册回来。
        synchronized(lock) { invalidateLoadLocked(id) }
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
        if (!pluginsEnabled) {
            synchronized(lock) {
                pages.clear()
                commands.clear()
                themes.clear()
                loadedIds.clear()
                loadedOnce = true
            }
            return
        }
        val appContext = context.applicationContext ?: context
        // 批次 90：先把上次升级失败留下的 .backup-* 收拾掉（目标缺失则回滚）。
        runCatching { PluginInstaller.recoverBackups(pluginsDir) }
        synchronized(lock) {
            this.appContext = appContext
            this.dexCacheRoot = dexCacheDir
            this.evaluator = evaluator
            // 加载期间插件若回调 isEInk() 会再次进入主题解析，这里用 loading 标记防止重入；
            // loadedOnce 在加载结束后才置位，其它线程的 ensureLoaded() 会阻塞在锁上等加载完成。
            loading = true
            try {
                // 批次 95：全量重载要让所有在途的单插件加载（install / setEnabled）结果作废，
                // 否则它们会在重载清空注册表之后 apply，覆盖新状态并重复调用插件 onCreate。
                for (plugin in listInstalled()) invalidateLoadLocked(plugin.manifest.id)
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
        if (!pluginsEnabled || loadedOnce || loading) return
        synchronized(lock) {
            if (loadedOnce || loading) return
            val context = appContext ?: return
            val cacheDir = dexCacheRoot ?: File(context.codeCacheDir, "plugin_dex")
            val eval = evaluator ?: { expr: String -> SymjaEngine.evaluateSync(expr) }
            loadEnabledPlugins(context, cacheDir, eval)
        }
    }

    /**
     * 幂等加载（批次 89）：已经加载过就不再全量重载；别的线程正在加载时本调用会等它结束
     * （加载全程持有 lock）。进入插件页 / 宿主代理页用它替代每次全量重载。
     */
    fun ensureLoadedBlocking(context: Context? = null) {
        if (!pluginsEnabled) return
        synchronized(lock) {
            if (loadedOnce || loading) return
            val ctx = context?.let { it.applicationContext ?: it } ?: appContext ?: return
            val cacheDir = dexCacheRoot ?: File(ctx.codeCacheDir, "plugin_dex")
            val eval = evaluator ?: { expr: String -> SymjaEngine.evaluateSync(expr) }
            loadEnabledPlugins(ctx, cacheDir, eval)
        }
    }

    /** 读 dex + 建类加载器 + 跑插件 onCreate（批次 90：重 I/O，调用方应尽量放在锁外）。 */
    private fun loadPluginResult(plugin: InstalledPlugin, context: Context): PluginLoadResult {
        val cacheRoot = dexCacheRoot ?: File(context.codeCacheDir, "plugin_dex")
        val eval: (String) -> String = { expr -> evaluator?.invoke(expr) ?: "" }
        return PluginLoader.load(plugin.dir, plugin.manifest, context, cacheRoot, eval)
    }

    private fun applyLoadResultLocked(id: String, result: PluginLoadResult) {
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

    private fun loadPluginLocked(plugin: InstalledPlugin, context: Context) {
        applyLoadResultLocked(plugin.manifest.id, loadPluginResult(plugin, context))
    }

    /**
     * 锁外完成 dex 读取与插件初始化，只在锁内更新注册表（批次 90）。
     * 安装 / 重新启用走这条路径，避免在全局锁里做重 I/O 阻塞 UI 线程上的主题与命令查询。
     */
    private fun nextLoadTokenLocked(id: String): Long {
        loadTokenSeq += 1
        loadTokens[id] = loadTokenSeq
        return loadTokenSeq
    }

    /** 让该插件所有在途加载的结果作废（禁用 / 卸载 / 覆盖安装时调用）。 */
    private fun invalidateLoadLocked(id: String) {
        loadTokenSeq += 1
        loadTokens[id] = loadTokenSeq
    }

    private fun loadPlugin(plugin: InstalledPlugin, context: Context) {
        val id = plugin.manifest.id
        val token = synchronized(lock) { nextLoadTokenLocked(id) }
        val result = loadPluginResult(plugin, context)
        synchronized(lock) {
            if (loadTokens[id] != token) {
                // 批次 92：只丢弃本次结果，不注销——失效方（禁用/卸载）已经自己注销过，
                // 这里再注销会把「更新的那次加载刚注册好的」结果抹掉。
                return@synchronized
            }
            if (!stateStore.isEnabled(id) || !File(pluginsDir, id).isDirectory) {
                // 状态与磁盘已经不一致（并发禁用 / 卸载）：宁可注销也不要注册一个不该存在的插件。
                unregisterLocked(id)
                stateStore.setError(id, null)
                return@synchronized
            }
            applyLoadResultLocked(id, result)
        }
    }

    private fun registerLocked(pluginId: String, host: PluginHostImpl) {
        unregisterLocked(pluginId)
        for (page in host.toolPages()) {
            pages[pluginId to page.id] = page
        }
        for (command in host.consoleCommands()) {
            // 批次 89：同名命令全部登记并按插件 id 排序（原先先注册者独吞，卸载后也不恢复）。
            val list = commands.getOrPut(command.name.trim().lowercase()) { ArrayList() }
            list.add(command)
            list.sortBy { it.pluginId }
        }
        for (theme in host.themes()) {
            themes[pluginId to theme.id] = RegisteredTheme(pluginId, theme)
        }
    }

    private fun unregisterLocked(pluginId: String) {
        pages.keys.removeAll { it.first == pluginId }
        val iterator = commands.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.value.removeAll { it.pluginId == pluginId }
            if (entry.value.isEmpty()) iterator.remove()
        }
        themes.keys.removeAll { it.first == pluginId }
        loadedIds.remove(pluginId)
    }

    fun toolPages(): List<PluginToolPage> = synchronized(lock) { pages.values.toList() }

    fun findToolPage(pluginId: String, toolId: String): PluginToolPage? =
        synchronized(lock) { pages[pluginId to toolId] }

    fun consoleCommands(): List<PluginConsoleCommand> =
        synchronized(lock) { commands.values.flatten() }

    /** 查同名命令里排序最靠前的一个（插件 id 字典序，行为与加载顺序无关）。 */
    fun findConsoleCommand(name: String): PluginConsoleCommand? =
        synchronized(lock) { commands[name.trim().lowercase()]?.firstOrNull() }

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

        /**
         * 确保启用插件已加载（单例）；**幂等**——已加载过就不再全量重载（批次 89）。
         * 冷启动由 CalApplication 的后台线程触发，页面里再调用只会等它结束，不会二次全量加载。
         */
        fun loadOnStartup(context: Context): PluginManager {
            val appContext = context.applicationContext ?: context
            val manager = get(appContext)
            manager.ensureLoadedBlocking(appContext)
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
