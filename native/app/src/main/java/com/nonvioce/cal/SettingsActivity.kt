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
import com.nonvioce.cal.tools.McpBindPolicy
import com.nonvioce.cal.tools.McpPortPolicy
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 设置页（批次 6），对照 Dart `lib/settings.dart` 的设置面板。
 *
 * 逐项对照 Dart 实际有的三项：
 *  1. MCP 服务器端口（默认 8734，1024..65535，含范围校验文案）；
 *  2. 近似值小数位数（默认 10，0..15 滑杆，即时落盘）；
 *  3. E-Ink 模式（开关，落盘后重建页面；返回主界面时主界面 onResume 重新读取并生效）。
 * 另含 Dart 设置面板里的「检查更新」：只有用户点「检查」才联网，不自动检查。
 *
 * 持久化走 [AppSettings]（SharedPreferences "settings"）；配色 MD3 语义色，
 * E-Ink 下白底黑字。控件全部是 Material 组件（TextInputLayout / Slider /
 * MaterialSwitch / MaterialButton）。
 */
class SettingsActivity : AppCompatActivity() {

    private var eInk = false
    private var appTheme = AppTheme.DEFAULT
    private lateinit var root: LinearLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var body: LinearLayout

    // MCP 端口与启动/停止（批次 7）
    private lateinit var portLayout: TextInputLayout
    private lateinit var portEdit: TextInputEditText
    private lateinit var mcpStatus: TextView
    private lateinit var mcpButton: MaterialButton
    private val handler = Handler(Looper.getMainLooper())
    private var lastShownError: String? = null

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
        eInk = appTheme == AppTheme.EINK
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
        applyInsets()
    }

    override fun onResume() {
        super.onResume()
        updateMcpStatus()
    }

    override fun onPause() {
        // 用户点返回/切走时 EditText 不一定失焦；合法输入在这里静默落盘。
        if (::portEdit.isInitialized) {
            val parsed = portEdit.text?.toString()?.trim()?.toIntOrNull()
            if (McpPortPolicy.validate(parsed) == null && parsed != null) {
                val changed = parsed != AppSettings.mcpPort(this)
                AppSettings.setMcpPort(this, parsed)
                if (changed && McpService.isRunning()) {
                    try {
                        ContextCompat.startForegroundService(
                            this,
                            Intent(this, McpService::class.java)
                                .setAction(McpService.ACTION_START)
                                .putExtra(McpService.EXTRA_PORT, parsed),
                        )
                    } catch (e: Exception) {
                        showMcpError("重启 MCP 服务失败：${e.javaClass.simpleName}: ${e.message}")
                    }
                }
            }
        }
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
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
        buildPortField()
        buildMcpSection()
        addDivider()
        buildApproxDigits()
        buildThemeSelector()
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

    private fun buildPortField() {
        portLayout = TextInputLayout(this).apply {
            setHint("MCP 服务器端口")
            setHelperText(
                "默认 ${AppSettings.DEFAULT_MCP_PORT}，仅监听 ${McpBindPolicy.BIND_ADDRESS}（仅本机可访问）。服务器正在运行时改端口会重启它。",
            )
            if (eInk) {
                setBoxBackgroundColor(Color.WHITE)
                setBoxStrokeColor(Color.BLACK)
                setHintTextColor(android.content.res.ColorStateList.valueOf(secondaryText()))
                setHelperTextColor(android.content.res.ColorStateList.valueOf(secondaryText()))
            }
        }
        portEdit = TextInputEditText(portLayout.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            setSingleLine(true)
            setText(AppSettings.mcpPort(this@SettingsActivity).toString())
            setTextColor(primaryText())
            setHintTextColor(secondaryText())
        }
        // TextInputLayout.addView 会把这里的 LayoutParams 原样塞给内部 inputFrame，
        // 随后在 updateInputLayoutMargins() 里强转成 LinearLayout.LayoutParams；
        // 传普通 ViewGroup.LayoutParams 会直接 ClassCastException（设置页闪退根因）。
        portLayout.addView(
            portEdit,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        portEdit.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                applyPort()
                true
            } else {
                false
            }
        }
        portEdit.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) applyPort()
        }

        body.addView(
            portLayout,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    /** 校验并落盘端口输入框；合法返回 true。文案与 Dart `lib/settings.dart` 一致。 */
    private fun applyPort(): Boolean {
        val parsed = portEdit.text?.toString()?.trim()?.toIntOrNull()
        val error = McpPortPolicy.validate(parsed)
        if (error != null) {
            portLayout.setError(error)
            return false
        }
        portLayout.setError(null)
        if (parsed != null) {
            val changed = parsed != AppSettings.mcpPort(this)
            AppSettings.setMcpPort(this, parsed)
            if (changed && McpService.isRunning()) {
                try {
                    ContextCompat.startForegroundService(
                        this,
                        Intent(this, McpService::class.java)
                            .setAction(McpService.ACTION_START)
                            .putExtra(McpService.EXTRA_PORT, parsed),
                    )
                } catch (_: Exception) {
                    // 服务重启失败由 McpService 状态区兜底展示。
                }
            }
            updateMcpStatus()
        }
        return true
    }

    private fun buildMcpSection() {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, dp(8))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(
            TextView(this).apply {
                text = "MCP 服务器"
                textSize = 14f
                setTextColor(primaryText())
            },
        )
        mcpStatus = TextView(this).apply {
            text = "未运行"
            textSize = 12f
            setTextColor(secondaryText())
            setPadding(0, dp(2), 0, 0)
        }
        titles.addView(mcpStatus)
        row.addView(
            titles,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )

        mcpButton = MaterialButton(this).apply {
            text = "启动"
            setAllCaps(false)
            cornerRadius = dp(20)
            minWidth = 0
            setOnClickListener { toggleMcp() }
        }
        styleTonalButton(mcpButton)
        row.addView(
            mcpButton,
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
        updateMcpStatus()
    }

    private fun toggleMcp() {
        if (McpService.isRunning()) stopMcp() else startMcp()
    }

    private fun startMcp() {
        if (!applyPort()) {
            Toast.makeText(this, "端口不合法，请先修正 MCP 服务器端口", Toast.LENGTH_LONG).show()
            return
        }
        val port = AppSettings.mcpPort(this)
        val error = McpPortPolicy.validate(port)
        if (error != null) {
            showMcpError(error)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
        McpService.clearError()
        lastShownError = null
        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, McpService::class.java)
                    .setAction(McpService.ACTION_START)
                    .putExtra(McpService.EXTRA_PORT, port),
            )
        } catch (e: Exception) {
            showMcpError("启动 MCP 服务失败：${e.javaClass.simpleName}: ${e.message}")
            return
        }
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                updateMcpStatus()
                val err = McpService.getLastError()
                if (!McpService.isRunning() && err != null && err != lastShownError) {
                    lastShownError = err
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                }
            }
        }, 400L)
    }

    private fun stopMcp() {
        try {
            startService(
                Intent(this, McpService::class.java).setAction(McpService.ACTION_STOP),
            )
        } catch (e: Exception) {
            showMcpError("停止 MCP 服务失败：${e.javaClass.simpleName}: ${e.message}")
            return
        }
        handler.postDelayed({
            if (!isFinishing && !isDestroyed) {
                lastShownError = null
                updateMcpStatus()
            }
        }, 250L)
    }

    private fun showMcpError(message: String) {
        if (::mcpStatus.isInitialized) {
            mcpStatus.text = message
            mcpStatus.setTextColor(mcpErrorColor())
        }
        lastShownError = message
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun updateMcpStatus() {
        if (!::mcpStatus.isInitialized || !::mcpButton.isInitialized) return
        val running = McpService.isRunning()
        val err = McpService.getLastError()
        if (running) {
            mcpStatus.text =
                "运行中 · 端口 ${McpService.getPort()} · 仅本机可访问（${McpBindPolicy.BIND_ADDRESS}）"
            mcpStatus.setTextColor(if (eInk) Color.BLACK else colorPrimary())
            mcpButton.text = "停止"
        } else {
            if (err != null) {
                mcpStatus.text = err
                mcpStatus.setTextColor(mcpErrorColor())
            } else {
                mcpStatus.text =
                    "未运行 · 端口 ${AppSettings.mcpPort(this)} · 仅本机可访问（${McpBindPolicy.BIND_ADDRESS}）"
                mcpStatus.setTextColor(secondaryText())
            }
            mcpButton.text = "启动"
        }
        styleTonalButton(mcpButton)
        if (running) lastShownError = null
    }

    private fun mcpErrorColor(): Int = if (eInk) Color.BLACK else color(
        com.google.android.material.R.attr.colorError,
        0xFFB00020.toInt(),
    )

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

        val accent = if (eInk) Color.BLACK else colorPrimary()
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
     * 批次 25：主题选择（默认浅色 MD3 / E-Ink / 樱花）。
     * 旧 E-Ink 开关统一并入这里；旧存档 eInk=true 在 AppSettings.theme() 里迁移成 EINK。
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
                text = "默认（浅色 MD3）/ E-Ink（灰阶）/ 樱花；切换后计算器、工具、控制台与对话框立即生效"
                textSize = 12f
                setTextColor(secondaryText())
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val accent = if (eInk) Color.BLACK else colorPrimary()
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val ids = mutableListOf<Pair<Int, AppTheme>>()
        for (t in AppTheme.entries) {
            val rbId = View.generateViewId()
            val rb = RadioButton(this).apply {
                id = rbId
                text = t.label
                textSize = 14f
                setTextColor(primaryText())
                buttonTintList = ColorStateList.valueOf(accent)
                isChecked = t == appTheme
            }
            ids.add(rbId to t)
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
            if (chosen != appTheme) {
                AppSettings.setTheme(this@SettingsActivity, chosen)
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

    private fun buildUpdateSection() {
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
        if (eInk) {
            button.backgroundTintList = ColorStateList.valueOf(Color.BLACK)
            button.setTextColor(Color.WHITE)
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
            setBackgroundColor(if (eInk) Color.BLACK else color(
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
                if (eInk) Color.BLACK else color(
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

    private fun pageBg(): Int = if (eInk) Color.WHITE else color(
        com.google.android.material.R.attr.colorSurface,
        Color.WHITE,
    )

    private fun primaryText(): Int = if (eInk) Color.BLACK else color(
        com.google.android.material.R.attr.colorOnSurface,
        Color.BLACK,
    )

    private fun secondaryText(): Int = if (eInk) Color.DKGRAY else color(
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
        WindowAppearance.applySystemBars(this, AppThemes.prefersLightSystemBars(appTheme))
    }
}
