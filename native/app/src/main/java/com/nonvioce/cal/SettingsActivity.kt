package com.nonvioce.cal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.nonvioce.cal.parity.UpdateCore
import com.nonvioce.cal.parity.UpdateCore.UpdateResult
import com.nonvioce.cal.parity.UpdateCore.UpdateStatus
import com.nonvioce.cal.plugin.PluginManager
import com.nonvioce.cal.plugin.ThemePalette
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 设置页（批次 6），对照 Dart `lib/settings.dart` 的设置面板。
 *
 * 批次 52 起移除 MCP 服务器区块；保留：
 *  1. 近似值小数位数（默认 10，0..15 滑杆，即时落盘）；
 *  2. 主题（内置：默认 MD3 / 樱花；插件主题：由已启用插件注册，如 E-Ink 主题插件）。
 * 另含 Dart 设置面板里的「检查更新」：只有用户点「检查」才联网，不自动检查。
 *
 * 持久化走 [AppSettings]（SharedPreferences "settings"）；内置主题走 MD3 语义色，
 * 插件主题按 ThemePalette 取色（如 E-Ink 白底黑字）。控件全部是 Material 组件（Slider / RadioButton / MaterialButton）。
 */
class SettingsActivity : AppCompatActivity() {

    private var palette: ThemePalette? = null
    private var themeKey = ""
    private var appTheme = AppTheme.DEFAULT
    private lateinit var root: LinearLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var body: LinearLayout

    // 检查更新状态
    private lateinit var updateStatus: TextView
    private lateinit var updateDetails: TextView
    private lateinit var checkButton: MaterialButton
    private lateinit var downloadButton: MaterialButton
    private var checking = false
    private var lastResult: UpdateResult? = null
    private val updateExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        appTheme = AppSettings.theme(this)
        AppThemes.apply(this, appTheme)
        super.onCreate(savedInstanceState)
        val resolved = AppThemes.resolve(this)
        palette = resolved.palette
        themeKey = resolved.storageValue
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
        applyInsets()
    }

    override fun onResume() {
        super.onResume()
        // 插件管理页里启停/卸载主题插件后返回：生效主题变化则重建设置页。
        if (AppThemes.key(this) != themeKey) recreate()
    }

    override fun onDestroy() {
        updateExecutor.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ 构建界面

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBg())
        }
        setContentView(root)

        toolbar = MaterialToolbar(this).apply {
            title = "设置"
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

        addHeader("设置")
        addDivider()
        buildApproxDigits()
        buildThemeSelector()
        addDivider()
        buildPluginSection()
        addDivider()
        buildUpdateSection()
    }

    private fun addHeader(text: String) {
        body.addView(
            TextView(this).apply {
                this.text = text
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(primaryText())
                setPadding(0, dp(8), 0, dp(12))
            },
        )
    }

    private fun buildApproxDigits() {
        val digits = AppSettings.approxDigits(this)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }
        row.addView(
            TextView(this).apply {
                text = "近似值小数位数"
                textSize = 14f
                setTextColor(primaryText())
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        val valueLabel = TextView(this).apply {
            text = digits.toString()
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(primaryText())
        }
        row.addView(valueLabel)
        body.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val accent = palette?.primary ?: colorPrimary()
        val slider = Slider(this).apply {
            valueFrom = AppSettings.MIN_DIGITS.toFloat()
            valueTo = AppSettings.MAX_DIGITS.toFloat()
            stepSize = 1f
            value = digits.toFloat().coerceIn(
                AppSettings.MIN_DIGITS.toFloat(),
                AppSettings.MAX_DIGITS.toFloat(),
            )
            setLabelFormatter { v -> v.toInt().toString() }
            setTrackActiveTintList(ColorStateList.valueOf(accent))
            setThumbTintList(ColorStateList.valueOf(accent))
        }
        slider.addOnChangeListener { _, value, fromUser ->
            val d = value.toInt()
            valueLabel.text = d.toString()
            if (fromUser) AppSettings.setApproxDigits(this, d)
        }
        body.addView(
            slider,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        body.addView(
            TextView(this).apply {
                text = "工具页的「（近似）」和计算器的「近似」都用这个位数。"
                textSize = 12f
                setTextColor(secondaryText())
            },
        )
    }

    /**
     * 批次 25：主题选择（默认浅色 MD3 / 樱花）。
     * 批次 86：列表合并「已启用插件注册的主题」（如 E-Ink 主题插件）；旧存档 eInk=true / "eink"
     * 由 AppSettings.themeValue() + AppThemes.resolve() 迁移到对应主题插件。
     */
    private fun buildThemeSelector() {
        body.addView(
            TextView(this).apply {
                text = "主题"
                textSize = 14f
                setTextColor(primaryText())
                setPadding(0, dp(16), 0, dp(2))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        body.addView(
            TextView(this).apply {
                text = "默认（浅色 MD3）/ 樱花，以及已启用插件注册的主题（如 E-Ink 主题插件）；切换后计算器、工具、控制台与对话框立即生效"
                textSize = 12f
                setTextColor(secondaryText())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val accent = palette?.primary ?: colorPrimary()
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        // (存储值, 显示名)：内置主题在前，插件主题在后（来自已启用且加载成功的插件）。
        val options = mutableListOf<Pair<String, String>>()
        for (t in AppTheme.entries) options.add(t.storageValue to t.label)
        for (theme in PluginManager.registeredThemes(this)) {
            options.add(theme.storageValue to theme.theme.name)
        }
        val ids = mutableListOf<Pair<Int, String>>()
        for ((value, label) in options) {
            val rbId = View.generateViewId()
            val rb = RadioButton(this).apply {
                id = rbId
                text = label
                textSize = 14f
                setTextColor(primaryText())
                buttonTintList = ColorStateList.valueOf(accent)
                isChecked = value == themeKey
            }
            ids.add(rbId to value)
            group.addView(
                rb,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            val chosen = ids.firstOrNull { it.first == checkedId }?.second ?: return@setOnCheckedChangeListener
            if (chosen != themeKey) {
                AppSettings.setThemeValue(this@SettingsActivity, chosen)
                // 立即重建当前设置页；返回其它页面时 onResume 检测主题变化后重建。
                recreate()
            }
        }
        body.addView(
            group,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 批次 63：设置页额外入口，进「插件管理」。 */
    private fun buildPluginSection() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(
            TextView(this).apply {
                text = "插件管理"
                textSize = 14f
                setTextColor(primaryText())
            },
        )
        titles.addView(
            TextView(this).apply {
                text = "已安装插件 / 官方插件库（默认不带任何插件）"
                textSize = 12f
                setTextColor(secondaryText())
                setPadding(0, dp(2), 0, 0)
            },
        )
        row.addView(
            titles,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        val openButton = MaterialButton(this).apply {
            text = "打开"
            setAllCaps(false)
            cornerRadius = dp(20)
            minWidth = 0
            setOnClickListener {
                startActivity(Intent(this@SettingsActivity, PluginManagerActivity::class.java))
            }
        }
        styleTonalButton(openButton)
        row.addView(
            openButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) },
        )
        body.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    private fun buildUpdateSection() {
        // 批次 99：F-Droid 自己负责更新，F-Droid 版不提供自更新入口。
        if (BuildConfig.FDROID) return
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(
            TextView(this).apply {
                text = "检查更新"
                textSize = 14f
                setTextColor(primaryText())
            },
        )
        updateStatus = TextView(this).apply {
            text = "手动检查 GitHub Release（不会自动联网）"
            textSize = 12f
            setTextColor(secondaryText())
            setPadding(0, dp(2), 0, 0)
        }
        titles.addView(updateStatus)
        row.addView(
            titles,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )

        checkButton = MaterialButton(this).apply {
            text = "检查"
            setAllCaps(false)
            cornerRadius = dp(20)
            minWidth = 0
            setOnClickListener { checkUpdate() }
        }
        styleTonalButton(checkButton)
        row.addView(
            checkButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) },
        )
        body.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        updateDetails = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(secondaryText())
            setPadding(0, dp(8), 0, 0)
            visibility = View.GONE
        }
        body.addView(
            updateDetails,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        downloadButton = MaterialButton(this).apply {
            text = "打开下载页"
            setAllCaps(false)
            cornerRadius = dp(20)
            minWidth = 0
            visibility = View.GONE
            setOnClickListener {
                val url = lastResult?.downloadUrl ?: return@setOnClickListener
                openInBrowser(url)
            }
        }
        styleTonalButton(downloadButton)
        body.addView(
            downloadButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) },
        )
    }

    private fun styleTonalButton(button: MaterialButton) {
        val p = palette
        if (p != null) {
            button.backgroundTintList = ColorStateList.valueOf(p.primary)
            button.setTextColor(p.onPrimary)
        } else {
            val bg = color(
                com.google.android.material.R.attr.colorSecondaryContainer,
                0xFFE8DEF8.toInt(),
            )
            val fg = color(
                com.google.android.material.R.attr.colorOnSecondaryContainer,
                0xFF1D192B.toInt(),
            )
            button.backgroundTintList = ColorStateList.valueOf(bg)
            button.setTextColor(fg)
        }
    }

    private fun addDivider() {
        val view = View(this).apply {
            setBackgroundColor(palette?.outline ?: color(
                com.google.android.material.R.attr.colorOutlineVariant,
                0xFFCAC4D0.toInt(),
            ))
        }
        body.addView(
            view,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1),
            ).apply { topMargin = dp(12); bottomMargin = dp(4) },
        )
    }

    // ------------------------------------------------------------------ 检查更新（仅手动）

    private fun checkUpdate() {
        if (BuildConfig.FDROID) return
        if (checking) return
        checking = true
        lastResult = null
        checkButton.isEnabled = false
        updateDetails.visibility = View.GONE
        downloadButton.visibility = View.GONE
        updateStatus.text = "正在连接 GitHub…"

        val current = BuildConfig.VERSION_NAME
        updateExecutor.execute {
            val result = try {
                val reply = UpdateClient.fetchReleases()
                UpdateCore.parseResponse(reply.status, reply.body, current)
            } catch (t: Exception) {
                UpdateCore.networkFailure(current, t)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                checking = false
                checkButton.isEnabled = true
                renderResult(result)
            }
        }
    }

    private fun renderResult(result: UpdateResult) {
        lastResult = result
        updateStatus.text = result.message
        updateStatus.setTextColor(
            if (result.status == UpdateStatus.FAILED) {
                palette?.error ?: color(
                    com.google.android.material.R.attr.colorError,
                    0xFFB00020.toInt(),
                )
            } else {
                secondaryText()
            },
        )

        when (result.status) {
            UpdateStatus.AVAILABLE -> {
                val lines = mutableListOf<String>()
                result.latestVersion?.let { lines.add("新版本 $it") }
                result.notes?.let { if (it.isNotEmpty()) lines.add(it) }
                if (lines.isEmpty()) {
                    updateDetails.visibility = View.GONE
                } else {
                    updateDetails.text = lines.joinToString("\n")
                    updateDetails.maxLines = 4
                    updateDetails.ellipsize = android.text.TextUtils.TruncateAt.END
                    updateDetails.visibility = View.VISIBLE
                }
                if (result.hasDownload) {
                    val url = result.downloadUrl.orEmpty()
                    downloadButton.text = if (url.endsWith(".apk")) "下载 APK" else "打开下载页"
                    downloadButton.visibility = View.VISIBLE
                    styleTonalButton(downloadButton)
                } else {
                    downloadButton.visibility = View.GONE
                }
            }

            UpdateStatus.UP_TO_DATE,
            UpdateStatus.NO_RELEASE,
            UpdateStatus.FAILED -> {
                updateDetails.visibility = View.GONE
                downloadButton.visibility = View.GONE
            }
        }
    }

    private fun openInBrowser(url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme != "http" && uri.scheme != "https") {
            Toast.makeText(this, AboutInfo.OPEN_URL_FAIL, Toast.LENGTH_LONG).show()
            return
        }
        val ok = try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            true
        } catch (_: Exception) {
            false
        }
        if (!ok) {
            Toast.makeText(this, AboutInfo.OPEN_URL_FAIL, Toast.LENGTH_LONG).show()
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

    private fun colorPrimary(): Int = color(
        com.google.android.material.R.attr.colorPrimary,
        0xFF6750A4.toInt(),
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
