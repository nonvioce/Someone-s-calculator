package com.nonvioce.cal

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.nonvioce.cal.plugin.PluginConsoleCommand
import com.nonvioce.cal.plugin.PluginManager
import com.nonvioce.cal.plugin.PluginToolPage
import com.nonvioce.cal.plugin.ThemePalette

/**
 * 已注册工具 / 命令页（批次 78）。
 *
 *  · 从计算器顶栏「插件工具」图标进入（原入口进插件管理页）；
 *  · 列出启用插件注册的工具页（点击进 [PluginToolHostActivity]）与控制台命令（名称/帮助）；
 *  · 没有注册项时提示去「设置 → 插件管理」安装并启用插件；
 *  · onResume 重新查询 [PluginManager]，卸载/启停后返回立即刷新；
 *  · 主题（内置 MD3 / 樱花 + 插件主题如 E-Ink）沿用 [AppThemes]，插件主题按 ThemePalette 取色。
 */
class RegisteredPluginsActivity : AppCompatActivity() {

    private var palette: ThemePalette? = null
    private var themeKey = ""
    private var appTheme = AppTheme.DEFAULT
    private lateinit var manager: PluginManager
    private lateinit var root: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var toolsHost: LinearLayout
    private lateinit var commandsHost: LinearLayout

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
        refreshRegistered()
    }

    override fun onResume() {
        super.onResume()
        if (AppThemes.key(this) != themeKey) {
            recreate()
            return
        }
        if (::toolsHost.isInitialized) refreshRegistered()
    }

    // ------------------------------------------------------------------ 构建界面

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBg())
        }
        setContentView(root)

        val toolbar = MaterialToolbar(this).apply {
            title = "已注册工具 / 命令"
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

        addHeader("工具页")
        toolsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(
            toolsHost,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        addDivider()
        addHeader("控制台命令")
        commandsHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(
            commandsHost,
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
        body.addView(
            View(this).apply {
                setBackgroundColor(
                    palette?.outline ?: color(
                        com.google.android.material.R.attr.colorOutlineVariant,
                        0xFFCAC4D0.toInt(),
                    ),
                )
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1),
            ).apply { topMargin = dp(12); bottomMargin = dp(4) },
        )
    }

    // ------------------------------------------------------------------ 已注册工具 / 命令

    /** 重新查询插件运行时注册表并重建列表；onResume 调用以反映卸载/启停结果。 */
    private fun refreshRegistered() {
        refreshRegistered(manager.toolPages(), manager.consoleCommands())
    }

    private fun refreshRegistered(pages: List<PluginToolPage>, commands: List<PluginConsoleCommand>) {
        toolsHost.removeAllViews()
        commandsHost.removeAllViews()
        if (pages.isEmpty() && commands.isEmpty()) {
            toolsHost.addView(
                hintView(
                    if (BuildConfig.FDROID) {
                        "F-Droid 版不含插件功能。"
                    } else {
                        "尚未注册任何工具页或控制台命令。\n请前往「设置 → 插件管理」安装并启用插件。"
                    },
                ),
            )
            commandsHost.addView(hintView("安装并启用插件后，其注册的控制台命令会显示在这里。"))
            return
        }
        if (pages.isEmpty()) {
            toolsHost.addView(hintView("暂无已注册的工具页。"))
        } else {
            for (page in pages) {
                toolsHost.addView(buildToolRow(page))
            }
        }
        if (commands.isEmpty()) {
            commandsHost.addView(hintView("暂无已注册的控制台命令。"))
        } else {
            for (command in commands) {
                commandsHost.addView(
                    TextView(this).apply {
                        text = "${command.name} — ${command.help}（插件 ${command.pluginId}）"
                        textSize = 12f
                        typeface = Typeface.MONOSPACE
                        setTextColor(secondaryText())
                        setPadding(0, dp(4), 0, dp(4))
                    },
                )
            }
        }
    }

    private fun buildToolRow(page: PluginToolPage): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(
            TextView(this).apply {
                text = page.name
                textSize = 14f
                setTextColor(primaryText())
            },
        )
        val desc = buildString {
            append("工具页 ").append(page.id).append(" · 插件 ").append(page.pluginId)
            if (page.description.isNotBlank()) append(" · ").append(page.description)
        }
        titles.addView(
            TextView(this).apply {
                text = desc
                textSize = 11f
                setTextColor(secondaryText())
            },
        )
        row.addView(
            titles,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        val open = MaterialButton(this).apply {
            text = "打开"
            setAllCaps(false)
            cornerRadius = dp(20)
            minWidth = 0
            setOnClickListener {
                startActivity(
                    Intent(this@RegisteredPluginsActivity, PluginToolHostActivity::class.java)
                        .putExtra(PluginToolHostActivity.EXTRA_PLUGIN_ID, page.pluginId)
                        .putExtra(PluginToolHostActivity.EXTRA_TOOL_ID, page.id)
                        .putExtra(PluginToolHostActivity.EXTRA_TITLE, page.name),
                )
            }
        }
        styleTonalButton(open)
        row.addView(
            open,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) },
        )
        return row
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
