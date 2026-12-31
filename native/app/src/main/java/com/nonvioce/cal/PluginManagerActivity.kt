package com.nonvioce.cal

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.nonvioce.cal.plugin.PluginManager
import com.nonvioce.cal.plugin.PluginRegistry
import com.nonvioce.cal.plugin.RegistryPlugin
import com.nonvioce.cal.plugin.ThemePalette
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 插件管理页（批次 63）。
 *
 *  · 已安装插件：名称/版本/启用开关/卸载/加载错误提示；
 *  · 官方插件库：后台拉取 [PluginRegistry.DEFAULT_REGISTRY_URL]，逐项展示版本/大小/描述并可安装；
 *  · 批次 78：本页只保留设置页入口；已注册工具 / 命令独立到 [RegisteredPluginsActivity]（顶栏「插件工具」）；
 *  · 说明文案：App 默认不带任何插件；第三方插件有风险，官方插件按索引 sha256 校验。
 * 配色：内置主题走 MD3 语义色（樱花由 [AppThemes.apply] 覆盖）；插件主题（如 E-Ink）按 ThemePalette 取色。
 */
class PluginManagerActivity : AppCompatActivity() {

    private var palette: ThemePalette? = null
    private var themeKey = ""
    private var appTheme = AppTheme.DEFAULT
    private lateinit var manager: PluginManager
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var installedHost: LinearLayout
    private lateinit var registryStatus: TextView
    private lateinit var registryHost: LinearLayout

    private var registryEntries: List<RegistryPlugin> = emptyList()
    private val installing = mutableSetOf<String>()
    private var fetchingRegistry = false

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    /**
     * 批次 97：本地 zip 导入。
     *
     * 走 SAF 的 [ActivityResultContracts.OpenDocument]（ACTION_OPEN_DOCUMENT）：由**系统文件选择器**
     * 选出文件，App 只拿到「被选中的那一个 URI」的**只读、一次性**授权——不需要申请
     * READ_EXTERNAL_STORAGE / MANAGE_EXTERNAL_STORAGE，也不需要 takePersistableUriPermission。
     * MIME 过滤不是权限边界（不少文件提供方把 .zip 报成 octet-stream 或不报），所以这里不过滤，
     * 真正的边界是「单个 URI 只读授权」+ 安装时对 zip 结构 / manifest / dex 的校验。
     */
    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) confirmImport(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        appTheme = AppSettings.theme(this)
        AppThemes.apply(this, appTheme)
        super.onCreate(savedInstanceState)
        val resolved = AppThemes.resolve(this)
        palette = resolved.palette
        themeKey = resolved.storageValue
        WindowCompat.setDecorFitsSystemWindows(window, false)
        manager = PluginManager.loadOnStartup(this)
        buildUi()
        applyInsets()
        refreshInstalled()
        fetchRegistry()
    }

    override fun onResume() {
        super.onResume()
        // 启停 / 卸载主题插件后生效主题可能变化：重建页面让配色立即生效。
        if (AppThemes.key(this) != themeKey) {
            recreate()
            return
        }
        if (this::installedHost.isInitialized) refreshInstalled()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 构建界面

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBg())
        }
        setContentView(root)

        val toolbar = MaterialToolbar(this).apply {
            title = "插件管理"
            setTitleTextColor(primaryText())
            setBackgroundColor(pageBg())
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationIconTint(primaryText())
            navigationContentDescription = "返回"
            setNavigationOnClickListener { finish() }
        }
        root.addView(
            toolbar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                actionBarSize(),
            ),
        )

        val scroll = ScrollView(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
        }
        scroll.addView(
            body,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
            ).apply { weight = 1f },
        )

        body.addView(
            TextView(this).apply {
                text = "本应用默认不带任何插件。插件从 GitHub 官方插件库按需安装；" +
                    "官方插件安装时会校验索引提供的 sha256。第三方插件拥有与宿主相同的运行权限，" +
                    "请只安装可信来源，安装前请自行评估风险。"
                textSize = 12f
                setTextColor(secondaryText())
                setPadding(0, dp(4), 0, dp(12))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        addHeader("已安装插件")
        installedHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(
            installedHost,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // 批次 99：F-Droid 版整体不含插件功能——不建导入入口、不建官方插件库区块。
        if (BuildConfig.FDROID) {
            body.addView(hintView("F-Droid 版不含插件功能：既不下载也不执行任何外部代码。"))
            return
        }

        // 批次 97：本地 zip 导入入口（SAF，不申请任何存储权限）。
        val importRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        importRow.addView(
            TextView(this).apply {
                text = "从本地导入插件包（zip）：由系统文件选择器选取，只读、不申请存储权限"
                textSize = 12f
                setTextColor(secondaryText())
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        val importButton = MaterialButton(this).apply {
            text = "选择文件…"
            setAllCaps(false)
            cornerRadius = dp(20)
            minWidth = 0
            setOnClickListener { importLauncher.launch(arrayOf("*/*")) }
        }
        styleTonalButton(importButton)
        importRow.addView(
            importButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) },
        )
        body.addView(
            importRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        addDivider()
        addHeader("官方插件库")
        val registryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        registryStatus = TextView(this).apply {
            text = "尚未拉取"
            textSize = 12f
            setTextColor(secondaryText())
        }
        registryRow.addView(
            registryStatus,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        val refreshButton = MaterialButton(this).apply {
            text = "刷新"
            setAllCaps(false)
            cornerRadius = dp(20)
            minWidth = 0
            setOnClickListener { fetchRegistry() }
        }
        styleTonalButton(refreshButton)
        registryRow.addView(
            refreshButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) },
        )
        body.addView(
            registryRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        body.addView(
            TextView(this).apply {
                text = "索引地址：${PluginRegistry.DEFAULT_REGISTRY_URL}"
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(secondaryText())
                setPadding(0, 0, 0, dp(8))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        registryHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(
            registryHost,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun addHeader(text: String) {
        body.addView(
            TextView(this).apply {
                this.text = text
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(primaryText())
                setPadding(0, dp(8), 0, dp(8))
            },
        )
    }

    private fun addDivider() {
        val view = View(this).apply {
            setBackgroundColor(
                palette?.outline ?: color(
                    com.google.android.material.R.attr.colorOutlineVariant,
                    0xFFCAC4D0.toInt(),
                ),
            )
        }
        body.addView(
            view,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1),
            ).apply { topMargin = dp(12); bottomMargin = dp(4) },
        )
    }

    // ------------------------------------------------------------------ 已安装插件

    private fun refreshInstalled() {
        val installed = manager.listInstalled()
        installedHost.removeAllViews()
        if (installed.isEmpty()) {
            installedHost.addView(hintView("尚未安装任何插件。"))
        } else {
            for (plugin in installed) {
                installedHost.addView(buildInstalledCard(plugin))
            }
        }
        renderRegistry(registryEntries)
    }

    private fun buildInstalledCard(plugin: com.nonvioce.cal.plugin.InstalledPlugin): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(
            TextView(this).apply {
                text = "${plugin.manifest.name}  v${plugin.manifest.version}"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(primaryText())
            },
        )
        val meta = buildString {
            append(plugin.manifest.id)
            append(" · API ").append(plugin.manifest.apiVersion)
            if (plugin.loaded) append(" · 已加载")
            if (!plugin.manifest.description.isBlank()) append("\n").append(plugin.manifest.description)
        }
        titles.addView(
            TextView(this).apply {
                text = meta
                textSize = 12f
                setTextColor(secondaryText())
                setPadding(0, dp(2), 0, 0)
            },
        )
        top.addView(
            titles,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        val toggle = MaterialSwitch(this).apply {
            text = "启用"
            textSize = 13f
            isChecked = plugin.enabled
            setOnCheckedChangeListener { _, checked ->
                if (!manager.setEnabled(plugin.manifest.id, checked)) {
                    Toast.makeText(this@PluginManagerActivity, "操作失败：插件不存在", Toast.LENGTH_SHORT).show()
                }
                refreshInstalled()
            }
        }
        top.addView(
            toggle,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) },
        )
        card.addView(
            top,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        plugin.error?.let { error ->
            card.addView(
                TextView(this).apply {
                    text = "加载失败：$error"
                    textSize = 12f
                    setTextColor(errorText())
                    setPadding(0, dp(4), 0, 0)
                },
            )
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(4), 0, 0)
        }
        val uninstall = MaterialButton(this).apply {
            text = "卸载"
            setAllCaps(false)
            cornerRadius = dp(20)
            minWidth = 0
            setOnClickListener {
                MaterialAlertDialogBuilder(this@PluginManagerActivity)
                    .setTitle("卸载 ${plugin.manifest.name}？")
                    .setMessage("将删除插件目录（${plugin.manifest.id}）并清除其启用状态与本地错误记录。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("卸载") { _, _ ->
                        if (!manager.uninstall(plugin.manifest.id)) {
                            Toast.makeText(this@PluginManagerActivity, "卸载失败：无法删除插件目录", Toast.LENGTH_SHORT).show()
                        }
                        refreshInstalled()
                    }
                    .show()
            }
        }
        styleTonalButton(uninstall)
        actions.addView(uninstall)
        card.addView(
            actions,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        return card
    }

    // ------------------------------------------------------------------ 官方插件库

    private fun fetchRegistry() {
        if (BuildConfig.FDROID) return
        if (fetchingRegistry) return
        fetchingRegistry = true
        registryStatus.text = "正在读取官方插件库…"
        registryStatus.setTextColor(secondaryText())
        executor.execute {
            val outcome = runCatching { PluginRegistry.fetch() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                fetchingRegistry = false
                outcome.onSuccess { entries ->
                    registryEntries = entries
                    registryStatus.text = if (entries.isEmpty()) "官方插件库为空" else "共 ${entries.size} 个插件"
                    registryStatus.setTextColor(secondaryText())
                    renderRegistry(entries)
                }.onFailure { error ->
                    registryEntries = emptyList()
                    registryStatus.text = error.message ?: "读取官方插件库失败"
                    registryStatus.setTextColor(errorText())
                    renderRegistry(emptyList())
                }
            }
        }
    }

    private fun renderRegistry(entries: List<RegistryPlugin>) {
        if (!this::registryHost.isInitialized) return
        registryHost.removeAllViews()
        val installedById = manager.listInstalled().associateBy { it.manifest.id }
        if (entries.isEmpty()) {
            registryHost.addView(hintView("没有可展示的官方插件。"))
            return
        }
        for (entry in entries) {
            val installed = installedById[entry.id]
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            card.addView(
                TextView(this).apply {
                    text = "${entry.name}  v${entry.version}"
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(primaryText())
                },
            )
            val meta = buildString {
                append("版本 ").append(entry.version)
                append(" · 大小 ").append(
                    entry.sizeBytes?.let(::formatSize) ?: "以下载时为准",
                )
                append(" · 最低 App 版本 ").append(entry.minAppVersion.ifBlank { "未声明" })
                append(" · ").append(if (entry.sha256 != null) "sha256 校验" else "未提供 sha256")
                if (entry.description.isNotBlank()) append("\n").append(entry.description)
            }
            card.addView(
                TextView(this).apply {
                    text = meta
                    textSize = 12f
                    setTextColor(secondaryText())
                    setPadding(0, dp(2), 0, 0)
                },
            )
            val actionRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(4), 0, 0)
            }
            val isInstalling = entry.id in installing
            val alreadySame = installed?.manifest?.version == entry.version
            val button = MaterialButton(this).apply {
                text = when {
                    isInstalling -> "安装中…"
                    alreadySame -> "已安装"
                    installed != null -> "更新到 v${entry.version}"
                    else -> "安装"
                }
                isEnabled = !isInstalling && !alreadySame
                setAllCaps(false)
                cornerRadius = dp(20)
                minWidth = 0
                setOnClickListener { confirmInstall(entry) }
            }
            styleTonalButton(button)
            actionRow.addView(button)
            card.addView(
                actionRow,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            registryHost.addView(
                card,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
    }

    private fun confirmInstall(entry: RegistryPlugin) {
        val verifyLine = if (entry.sha256 != null) {
            "安装时将校验 sha256：${entry.sha256.take(12)}…"
        } else {
            "该条目未提供 sha256，将跳过整包校验，请确认来源可信。"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("安装 ${entry.name} v${entry.version}？")
            .setMessage("来源：${entry.url}\n$verifyLine")
            .setNegativeButton("取消", null)
            .setPositiveButton("安装") { _, _ -> installPlugin(entry) }
            .show()
    }

    // ------------------------------------------------------------------ 本地 zip 导入（批次 97）

    private fun displayNameOf(uri: Uri): String {
        val fromProvider = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
        }.getOrNull()
        return fromProvider?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "（未知文件）"
    }

    private fun confirmImport(uri: Uri) {
        val name = displayNameOf(uri)
        MaterialAlertDialogBuilder(this)
            .setTitle("导入本地插件包？")
            .setMessage(
                "文件：$name\n\n本地包没有索引提供的 sha256，安装时会跳过整包校验。" +
                    "第三方插件拥有与宿主相同的运行权限，请确认来源可信。",
            )
            .setNegativeButton("取消", null)
            .setPositiveButton("导入") { _, _ -> importFromUri(uri, name) }
            .show()
    }

    private fun importFromUri(uri: Uri, name: String) {
        registryStatus.text = "正在导入 $name…"
        registryStatus.setTextColor(secondaryText())
        executor.execute {
            val outcome = runCatching {
                // 只读打开；授权随本次选择结束即失效，不申请持久化授权。
                contentResolver.openInputStream(uri)?.use { input -> manager.installFromStream(input) }
                    ?: throw IllegalStateException("无法打开所选文件")
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                outcome.onSuccess { installed ->
                    registryStatus.text = "已导入 ${installed.manifest.name} v${installed.manifest.version}"
                    registryStatus.setTextColor(secondaryText())
                    Toast.makeText(this, "已导入 ${installed.manifest.name}", Toast.LENGTH_SHORT).show()
                }.onFailure { error ->
                    val message = error.message ?: error.javaClass.simpleName
                    registryStatus.text = "导入失败：$message"
                    registryStatus.setTextColor(errorText())
                    Toast.makeText(this, "导入失败：$message", Toast.LENGTH_LONG).show()
                }
                refreshInstalled()
            }
        }
    }

    private fun installPlugin(entry: RegistryPlugin) {
        if (entry.id in installing) return
        installing.add(entry.id)
        registryStatus.text = "正在安装 ${entry.name} v${entry.version}…"
        registryStatus.setTextColor(secondaryText())
        renderRegistry(registryEntries)
        executor.execute {
            val outcome = runCatching { manager.installFromUrl(entry.url, entry.sha256) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                installing.remove(entry.id)
                outcome.onSuccess { installed ->
                    registryStatus.text = "已安装 ${installed.manifest.name} v${installed.manifest.version}"
                    registryStatus.setTextColor(secondaryText())
                    Toast.makeText(
                        this,
                        "已安装 ${installed.manifest.name}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }.onFailure { error ->
                    val message = error.message ?: error.javaClass.simpleName
                    registryStatus.text = "安装失败：$message"
                    registryStatus.setTextColor(errorText())
                    Toast.makeText(this, "安装失败：$message", Toast.LENGTH_LONG).show()
                }
                refreshInstalled()
            }
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun hintView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTextColor(secondaryText())
        setPadding(0, dp(4), 0, dp(8))
    }

    private fun styleTonalButton(button: MaterialButton) {
        val p = palette
        if (p != null) {
            button.backgroundTintList = ColorStateList.valueOf(p.primary)
            button.setTextColor(p.onPrimary)
        } else {
            button.backgroundTintList = ColorStateList.valueOf(
                color(com.google.android.material.R.attr.colorSecondaryContainer, 0xFFE8DEF8.toInt()),
            )
            button.setTextColor(
                color(com.google.android.material.R.attr.colorOnSecondaryContainer, 0xFF1D192B.toInt()),
            )
        }
    }

    // ------------------------------------------------------------------ 颜色 / 尺寸

    private fun pageBg(): Int = palette?.background ?: color(
        com.google.android.material.R.attr.colorSurface,
        Color.WHITE,
    )

    private fun primaryText(): Int = palette?.onSurface ?: color(
        com.google.android.material.R.attr.colorOnSurface,
        Color.BLACK,
    )

    private fun secondaryText(): Int = palette?.onSurfaceVariant ?: color(
        com.google.android.material.R.attr.colorOnSurfaceVariant,
        Color.DKGRAY,
    )

    private fun errorText(): Int = palette?.error ?: color(
        com.google.android.material.R.attr.colorError,
        0xFFB00020.toInt(),
    )

    private fun color(attr: Int, fallback: Int): Int =
        MaterialColors.getColor(window.decorView, attr, fallback)

    private fun actionBarSize(): Int {
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)
        return TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        WindowAppearance.applySystemBars(this, AppThemes.prefersLightSystemBars(this))
    }
}
