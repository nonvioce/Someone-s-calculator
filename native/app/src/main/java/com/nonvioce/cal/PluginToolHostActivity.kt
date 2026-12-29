package com.nonvioce.cal

import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.nonvioce.cal.plugin.PluginManager
import com.nonvioce.cal.plugin.ThemePalette

/**
 * 宿主代理页（批次 63）：按 `pluginId + toolId` 承载插件通过
 * [com.nonvioce.cal.plugin.PluginHost.registerToolPage] 注册的工具页 View。
 * 插件 View 创建/渲染抛出的 Throwable 在这里兜住并显示错误，不影响宿主。
 */
class PluginToolHostActivity : AppCompatActivity() {

    private var palette: ThemePalette? = null
    private var appTheme = AppTheme.DEFAULT

    /** 批次 91：插件工具页实例，供 onSaveInstanceState 写状态。 */
    private var pluginView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        appTheme = AppSettings.theme(this)
        AppThemes.apply(this, appTheme)
        super.onCreate(savedInstanceState)
        palette = AppThemes.palette(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val pluginId = intent.getStringExtra(EXTRA_PLUGIN_ID).orEmpty()
        val toolId = intent.getStringExtra(EXTRA_TOOL_ID).orEmpty()
        val manager = PluginManager.loadOnStartup(this)
        val page = manager.findToolPage(pluginId, toolId)
        val pageTitle = page?.name
            ?: intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "插件工具" }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBg())
        }
        setContentView(root)

        val toolbar = MaterialToolbar(this).apply {
            title = pageTitle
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

        val contentHost = FrameLayout(this)
        root.addView(
            contentHost,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
            ).apply { weight = 1f },
        )

        if (page == null) {
            contentHost.addView(
                messageView("插件工具页不可用（插件未启用或未注册）"),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        } else {
            try {
                val created = page.factory(this)
                pluginView = created
                // 批次 91：可选状态恢复（老插件不实现该接口时为空操作）。
                (created as? com.nonvioce.cal.plugin.PluginStatefulView)
                    ?.restorePluginState(savedInstanceState)
                contentHost.addView(
                    created,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            } catch (t: Throwable) {
                val detail = t.message?.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
                contentHost.addView(
                    messageView("插件工具页创建失败：${t.javaClass.simpleName}$detail"),
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        WindowAppearance.applySystemBars(this, AppThemes.prefersLightSystemBars(this))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // 批次 91：把插件页状态存进 Activity 的 Bundle，重建时原样恢复。
        (pluginView as? com.nonvioce.cal.plugin.PluginStatefulView)?.savePluginState(outState)
    }

    private fun messageView(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(primaryText())
        setPadding(dp(24), dp(32), dp(24), dp(32))
    }

    private fun pageBg(): Int = palette?.background ?: color(
        com.google.android.material.R.attr.colorSurface,
        Color.WHITE,
    )

    private fun primaryText(): Int = palette?.onSurface ?: color(
        com.google.android.material.R.attr.colorOnSurface,
        Color.BLACK,
    )

    private fun color(attr: Int, fallback: Int): Int =
        MaterialColors.getColor(window.decorView, attr, fallback)

    private fun actionBarSize(): Int {
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)
        return TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_PLUGIN_ID = "plugin_id"
        const val EXTRA_TOOL_ID = "tool_id"
        const val EXTRA_TITLE = "tool_title"
    }
}
