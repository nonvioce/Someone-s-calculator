package com.nonvioce.cal

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.nonvioce.cal.keypad.CalcKey
import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.keypad.KeypadView
import com.nonvioce.cal.parity.FunctionSignatureBook
import com.nonvioce.cal.parity.SessionHistoryStore
import com.nonvioce.cal.parity.recentHistoryForPreview
import com.nonvioce.cal.parity.formatCalculatorResult
import com.nonvioce.cal.parity.SessionStore
import com.nonvioce.cal.parity.paramHintForCalculator
import com.nonvioce.cal.ui.ConsoleActivity
import com.nonvioce.cal.ui.DisplaySpec
import com.nonvioce.cal.ui.EditView
import com.nonvioce.cal.ui.MathPalette
import com.nonvioce.cal.ui.NavRailView
import com.nonvioce.cal.ui.TexView
import com.nonvioce.cal.ui.buildParamHintSpannable

/**
 * 主计算页（批次 1）。
 *
 *  · 输入区是自绘的结构化编辑器（[EditView] + ExprDoc），键面直接驱动编辑动作；
 *  · 结果区用 [TexView] 画 Symja 的 TeX，解析失败退回纯文本；
 *  · 长结果不缩字号：宽了横向滚、高了纵向滚（沿用 main 的 result_viewport 口径）；
 *  · E-Ink 覆盖键面 / 输入区 / 结果区 / 窗口底色。
 */
class CalculatorActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var historyStore: SessionHistoryStore
    private var approximate = false
    private var eInk = false
    private var appTheme = AppTheme.DEFAULT
    private var approxDigits = AppSettings.DEFAULT_APPROX_DIGITS

    private lateinit var root: LinearLayout
    private lateinit var display: LinearLayout
    private lateinit var navRail: NavRailView
    private lateinit var input: EditView
    private lateinit var paramHintView: TextView
    private var signatureBook: FunctionSignatureBook = FunctionSignatureBook.EMPTY
    private lateinit var historyScroll: ScrollView
    private lateinit var historyPreview: LinearLayout
    private lateinit var result: TexView
    private lateinit var keypadHost: ScrollView

    private val handler = Handler(Looper.getMainLooper())
    private val historyExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val startupExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val previewRunnable = Runnable { evaluate(preview = true) }
    private var seq = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        appTheme = AppSettings.theme(this)
        AppThemes.apply(this, appTheme)
        super.onCreate(savedInstanceState)
        prefs = AppSettings.prefs(this)
        approximate = prefs.getBoolean(AppSettings.KEY_APPROXIMATE, false)
        eInk = appTheme == AppTheme.EINK
        approxDigits = AppSettings.approxDigits(this)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_calculator)

        root = findViewById(R.id.root)
        display = findViewById(R.id.display)
        navRail = findViewById(R.id.navRail)
        input = findViewById(R.id.input)
        paramHintView = findViewById(R.id.paramHint)
        signatureBook = runCatching {
            val json = assets.open("function_signatures.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            FunctionSignatureBook.parse(json)
        }.getOrDefault(FunctionSignatureBook.EMPTY)
        historyScroll = findViewById(R.id.historyScroll)
        historyPreview = findViewById(R.id.historyPreview)
        result = findViewById(R.id.result)
        keypadHost = findViewById(R.id.keypadHost)

        // 显示区字号按 DisplaySpec 统一设定（表达式 28sp / 结果 40sp，结果不缩字号）。
        input.fontSizePx = DisplaySpec.EXPRESSION_SP * resources.displayMetrics.scaledDensity
        result.fontSizePx = DisplaySpec.RESULT_SP * resources.displayMetrics.scaledDensity

        setupNavRail()
        applyInsets()
        applyEInk()
        setupInput()
        setupKeypad()
        historyPreview.setOnClickListener { showHistoryDialog() }
        // 批次 32：共享 store 的磁盘读取与会话 defs 回灌挪到后台线程，主线程先渲染空历史。
        startupExecutor.execute {
            val store = SessionHistoryStore.shared(filesDir)
            val savedDefs = store.savedDefs()
            if (savedDefs.isNotEmpty()) {
                runCatching { SymjaEngine.importDefsSync(savedDefs) }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                historyStore = store
                updateHistoryPreview()
                if (!input.isEmpty) evaluate(preview = true)
            }
        }

        savedInstanceState?.getString(STATE_INPUT)?.let { input.restoreState(it) }
        // 深色/浅色切换会 recreate（manifest 不拦 uiMode）；恢复出来的表达式要重新求值，
        // 否则结果区会空着。
        if (!input.isEmpty) evaluate(preview = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_INPUT, input.saveState())
    }

    /**
     * 从设置页返回时重新读取持久化设置：
     * · E-Ink 变化 → recreate 让整套配色立即生效；
     * · 近似位数变化 → 更新并重新预览当前表达式（立即生效）。
     */
    override fun onResume() {
        super.onResume()
        // 共享 store 已在控制台记录新条目；返回主页面时刷新历史预览。
        updateHistoryPreview()
        val latestTheme = AppSettings.theme(this)
        if (latestTheme != appTheme) {
            appTheme = latestTheme
            eInk = latestTheme == AppTheme.EINK
            recreate()
            return
        }
        val latestDigits = AppSettings.approxDigits(this)
        if (latestDigits != approxDigits) {
            approxDigits = latestDigits
            if (!input.isEmpty) evaluate(preview = true)
        }
    }

    // ------------------------------------------------------------------ 顶栏图标条

    private fun setupNavRail() {
        navRail.setApproximate(approximate)
        navRail.setEInk(eInk)
        navRail.setCallbacks(
            onToggle = { /* 展开/收起只占顶栏一条，不挤压键盘 */ },
            onTools = { startActivity(Intent(this, ToolsHomeActivity::class.java)) },
            onConsole = { startActivity(Intent(this, ConsoleActivity::class.java)) },
            onMcp = { showMcpDialog() },
            onSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
            onAbout = { startActivity(Intent(this, AboutActivity::class.java)) },
            onApproxToggle = { toggleApproximate() },
            onFunctions = { showFunctionPalette() },
        )
    }

    private fun toggleApproximate() {
        approximate = !approximate
        prefs.edit().putBoolean(AppSettings.KEY_APPROXIMATE, approximate).apply()
        navRail.setApproximate(approximate)
        evaluate(preview = true)
    }

    private fun showFunctionPalette() {
        FunctionPaletteDialog.show(this, eInk) { name, kind ->
            when (kind) {
                FunctionPaletteDialog.PickKind.FUNCTION -> input.makeFunction(name)
                FunctionPaletteDialog.PickKind.CONSTANT -> input.insertLiteral(name)
            }
            schedulePreview()
        }
    }

    private fun showMcpDialog() {
        val running = McpService.isRunning()
        val port = if (running && McpService.getPort() > 0) McpService.getPort() else AppSettings.mcpPort(this)
        val status = if (running) {
            "运行中 · 端口 $port · 仅本机可访问（127.0.0.1）"
        } else {
            "未运行 · 端口 $port · 仅本机可访问（127.0.0.1）"
        }
        val err = McpService.getLastError()
        val message = if (!running && err != null) "$status\n$err" else status
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("MCP 服务器")
            .setMessage(message)
            .setPositiveButton(if (running) "停止" else "启动") { _, _ ->
                try {
                    if (running) {
                        startService(
                            Intent(this, McpService::class.java).setAction(McpService.ACTION_STOP),
                        )
                    } else {
                        // 最小权限（批次 34）：不申请 POST_NOTIFICATIONS，直接拉起前台服务；
                        // Android 13+ 未授通知权限时 FGS 仍能启动，只是前台通知不显示。
                        ContextCompat.startForegroundService(
                            this,
                            Intent(this, McpService::class.java)
                                .setAction(McpService.ACTION_START)
                                .putExtra(McpService.EXTRA_PORT, AppSettings.mcpPort(this)),
                        )
                    }
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        "MCP 操作失败：${e.javaClass.simpleName}: ${e.message}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
            .setNeutralButton("设置") { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .setNegativeButton("关闭", null)
            .create()
        dialog.show()
        if (eInk) {
            dialog.window?.setBackgroundDrawable(
                android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.BLACK)
                    cornerRadius = dp(12).toFloat()
                },
            )
            val titleId = resources.getIdentifier("alertTitle", "id", packageName)
            if (titleId != 0) dialog.findViewById<TextView>(titleId)?.setTextColor(Color.BLACK)
            dialog.findViewById<TextView>(android.R.id.message)?.setTextColor(Color.BLACK)
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.BLACK)
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.setTextColor(Color.BLACK)
            dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.BLACK)
        }
    }

    // ------------------------------------------------------------------ 输入

    private fun setupInput() {
        // 键面就是键盘；输入区是自绘的 ExprDoc 编辑器。
        input.onChanged = {
            schedulePreview()
            updateParamHint()
        }
    }

    /**
     * 批次 47：光标在某个函数的参数槽里时，在输入区下方显示签名 + 当前第几个参数 + 示例，
     * 当前参数加粗换色（E-Ink 再加下划线）；不在任何函数里则隐藏。
     */
    private fun updateParamHint() {
        val hint = paramHintForCalculator(input.doc, signatureBook)
        if (hint == null) {
            paramHintView.visibility = View.GONE
            return
        }
        val activeColor = if (eInk) {
            Color.BLACK
        } else {
            MaterialColors.getColor(
                display,
                com.google.android.material.R.attr.colorPrimary,
                Color.BLACK,
            )
        }
        paramHintView.text = buildParamHintSpannable(hint, activeColor, eInk)
        paramHintView.visibility = View.VISIBLE
    }

    private fun setupKeypad() {
        val keypad = KeypadView(this)
        keypadHost.addView(
            keypad,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        keypad.setPages(CalcKeypad.pages, eInk) { key -> onKey(key) }
    }

    /**
     * 显示区最上方的历史预览（批次 13）：最近最多 6 条，旧→新，越旧越淡；
     * 结果用 [TexView] 渲染（与结果区同一套 TeX / 解析失败退回文本），
     * 旧条目按 [DisplaySpec.HISTORY_FADE_ALPHAS] 调 alpha（E-Ink 下即灰阶）。
     * 没有历史时保留占位（INVISIBLE），让表达式/结果行仍贴底相邻。
     */
    private fun updateHistoryPreview() {
        if (!::historyStore.isInitialized) return
        val lines = recentHistoryForPreview(
            historyStore.history(),
            DisplaySpec.HISTORY_MAX_VISIBLE,
        )
        historyPreview.removeAllViews()
        if (lines.isEmpty()) {
            historyPreview.visibility = View.GONE
            historyScroll.visibility = View.INVISIBLE
            return
        }
        val variant = if (eInk) {
            Color.BLACK
        } else {
            MaterialColors.getColor(
                display,
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                Color.BLACK,
            )
        }
        val historyMathColors = result.mathColors
        val historyFontPx = DisplaySpec.HISTORY_SP * resources.displayMetrics.scaledDensity
        val historyErrorColor = if (eInk) Color.BLACK else variant
        val historyEntryGapPx = dp(DisplaySpec.HISTORY_ENTRY_GAP_DP)
        lines.forEachIndexed { index, line ->
            val alpha = DisplaySpec.HISTORY_FADE_ALPHAS[
                line.fadeIndex.coerceIn(0, DisplaySpec.HISTORY_FADE_ALPHAS.lastIndex)
            ]
            // 批次 15：每条历史单行 `式子 = 结果`（line.tex 已拼好）；放不下就横向滚动，
            // 不缩字号；父行统一 alpha（旧条目淡显；E-Ink 下即灰阶）。
            val rowScroll = HorizontalScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    if (index > 0) topMargin = historyEntryGapPx
                }
                isFillViewport = true
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                // 横向滚动容器会吃掉点击，保留点历史条目打开历史对话框的既有行为。
                setOnClickListener { showHistoryDialog() }
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                )
                this.alpha = alpha
            }
            val failed = line.resultText == "（失败）"
            if (failed && line.inputTex != null) {
                val inputTex = TexView(this).apply {
                    mathColors = historyMathColors
                    fontSizePx = historyFontPx
                    errorTextColor = historyErrorColor
                    setResult(line.inputTex, line.input, false)
                }
                row.addView(inputTex, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ))
                row.addView(TextView(this).apply {
                    text = "  （失败）"
                    textSize = DisplaySpec.HISTORY_SP
                    typeface = android.graphics.Typeface.MONOSPACE
                    setTextColor(variant)
                })
            } else {
                val historyTex = TexView(this).apply {
                    mathColors = historyMathColors
                    fontSizePx = historyFontPx
                    errorTextColor = historyErrorColor
                    setResult(line.tex, line.text, false)
                }
                row.addView(historyTex, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ))
            }
            rowScroll.addView(row)
            historyPreview.addView(rowScroll)
        }
        historyPreview.visibility = View.VISIBLE
        historyScroll.visibility = View.VISIBLE
    }

    private fun schedulePreview() {
        handler.removeCallbacks(previewRunnable)
        handler.postDelayed(previewRunnable, 500)
    }

    // ------------------------------------------------------------------ 按键动作

    /** 键面显示的符号与 Symja 标识符不同时，输入区用可见符号显示（表达式仍送标识符）。 */
    private fun keyDisplay(payload: String): String? = when (payload) {
        "Pi" -> "π"
        "E" -> "e"
        "I" -> "i"
        "Infinity" -> "∞"
        "*" -> "×"
        else -> null
    }

    private fun onKey(key: CalcKey) {
        when (key.action) {
            KeyAction.CHAR -> {
                val display = keyDisplay(key.payload)
                if (display != null) {
                    input.insertLiteral(key.payload, display)
                } else {
                    input.insertChar(key.payload)
                }
            }
            KeyAction.SCIENTIFIC -> input.insertScientific()
            KeyAction.FUNCTION -> input.makeFunction(key.payload)
            KeyAction.FUNCTION_PREFIXED -> input.makeFunction(key.payload, key.prefill)
            KeyAction.BIG_OP ->
                input.makeBigOp(
                    key.payload,
                    variable = key.prefill.getOrNull(0)?.ifEmpty { "x" } ?: "x",
                    lower = key.prefill.getOrNull(1).orEmpty(),
                    upper = key.prefill.getOrNull(2).orEmpty(),
                )
            KeyAction.SQRT -> input.makeFunction("Sqrt")
            KeyAction.GROUP -> input.makeGroup()
            KeyAction.BRACE -> input.makeBrace()
            KeyAction.POWER -> input.makePower()
            KeyAction.FRAC -> input.makeFraction()
            KeyAction.COMMA -> if (!input.nextArgument()) input.insertLiteral(",")
            KeyAction.SUBST -> input.insertLiteral("/. x -> ")
            KeyAction.LEFT -> input.moveCursor(-1)
            KeyAction.RIGHT -> input.moveCursor(1)
            KeyAction.BACKSPACE -> input.backspace()
            KeyAction.CLEAR -> input.clearAll()
            KeyAction.RESET -> {
                resetSession()
                return
            }
            KeyAction.COMMIT -> {
                evaluate(preview = false)
                return
            }
            KeyAction.ANS -> input.insertLiteral("%", display = "ANS")

            KeyAction.SHIFT -> Unit
        }
        schedulePreview()
    }

    /**
     * CLR 长按 reset（对齐 Dart 控制台 reset / SymjaSession.clearAll）：
     * 清空当前表达式与结果、全部用户变量和 `%`、会话历史，并把空会话落盘。
     */
    private fun resetSession() {
        handler.removeCallbacks(previewRunnable)
        seq++
        input.clearAll()
        handler.removeCallbacks(previewRunnable)
        result.alpha = 1f
        result.clearResult()
        if (::historyStore.isInitialized) {
            historyStore.clearHistory()
            historyExecutor.execute { historyStore.save(defs = emptyList()) }
        }
        updateHistoryPreview()
        SymjaEngine.clearAllAsync { }
    }

    // ------------------------------------------------------------------ 求值

    private fun evaluate(preview: Boolean) {
        val expr = input.symjaText.trim()
        if (expr.isEmpty() || expr == "Null") {
            seq++
            result.alpha = 1f
            result.clearResult()
            return
        }

        // 上下限只填了一边：直接给出可读错误，不送进 Symja 换一堆看不懂的话。
        val boundsError = input.incompleteBoundsError
        if (boundsError != null) {
            handler.removeCallbacks(previewRunnable)
            seq++
            result.alpha = 1f
            result.setResult(null, boundsError, true)
            return
        }

        handler.removeCallbacks(previewRunnable)
        val request = ++seq
        result.alpha = 0.55f
        SymjaEngine.evaluateAsync(expr, approximate, preview, approxDigits) { r ->
            runOnUiThread {
                if (request != seq || isFinishing || isDestroyed) return@runOnUiThread
                result.alpha = 1f
                if (r.ok) {
                    val display = formatCalculatorResult(r.text.orEmpty(), r.tex)
                    result.setResult(display.second, display.first, false)
                    if (!preview && ::historyStore.isInitialized) {
                        historyStore.record(expr, r.text.orEmpty(), r.elapsedMs, display.second)
                    }
                } else {
                    result.setResult(null, r.error ?: "未知错误", true)
                    if (!preview && ::historyStore.isInitialized) {
                        historyStore.record(expr, null, r.elapsedMs, null)
                    }
                }
                if (!preview) {
                    updateHistoryPreview()
                    if (::historyStore.isInitialized) {
                        historyExecutor.execute {
                            val defs = runCatching { SymjaEngine.exportDefsSync() }.getOrDefault(emptyList())
                            historyStore.save(defs = defs)
                        }
                    }
                }
            }
        }
    }

    private fun showHistoryDialog() {
        if (!::historyStore.isInitialized) return
        val entries = historyStore.history()
        val content = if (entries.isEmpty()) {
            "（无历史）"
        } else {
            entries.takeLast(50).mapIndexed { i, e ->
                val shownInput = com.nonvioce.cal.parity.displayMathText(e.input)
                val body = e.text?.let { "= ${com.nonvioce.cal.parity.displayMathText(it)}" } ?: "（失败）"
                "[${entries.size - entries.takeLast(50).size + i + 1}] $shownInput  $body"
            }.joinToString("\n")
        }
        val tv = TextView(this).apply {
            text = content
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setTextColor(if (eInk) Color.BLACK else MaterialColors.getColor(
                window.decorView,
                com.google.android.material.R.attr.colorOnSurface,
                Color.BLACK,
            ))
        }
        val scroll = ScrollView(this).apply { addView(tv) }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("历史记录")
            .setView(scroll)
            .setPositiveButton("关闭", null)
            .create()
        dialog.show()
        if (eInk) {
            dialog.window?.setBackgroundDrawable(
                android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.BLACK)
                    cornerRadius = dp(12).toFloat()
                },
            )
            val titleId = resources.getIdentifier("alertTitle", "id", packageName)
            if (titleId != 0) dialog.findViewById<TextView>(titleId)?.setTextColor(Color.BLACK)
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.BLACK)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ 系统栏 / E-Ink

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

    private fun applyEInk() {
        applyMathColors()
        navRail.setEInk(eInk)
        if (!eInk) return
        val white = Color.WHITE
        window.setBackgroundDrawable(ColorDrawable(white))
        root.setBackgroundColor(white)
        display.setBackgroundColor(white)
        navRail.setEInk(true)
    }

    /** 自绘视图不吃 XML 的 textColor，颜色必须在代码里喂进去。 */
    private fun applyMathColors() {
        if (eInk) {
            input.mathColors = MathPalette.eInk()
            result.mathColors = MathPalette.eInk()
            result.errorTextColor = Color.BLACK
            paramHintView.setTextColor(Color.BLACK)
            return
        }
        val surface = MaterialColors.getColor(
            display,
            com.google.android.material.R.attr.colorSurface,
            Color.WHITE,
        )
        val onSurface = MaterialColors.getColor(
            display,
            com.google.android.material.R.attr.colorOnSurface,
            Color.BLACK,
        )
        paramHintView.setTextColor(
            MaterialColors.getColor(
                display,
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                onSurface,
            ),
        )
        val primary = MaterialColors.getColor(
            display,
            com.google.android.material.R.attr.colorPrimary,
            onSurface,
        )
        val outline = MaterialColors.getColor(
            display,
            com.google.android.material.R.attr.colorOutlineVariant,
            onSurface,
        )
        val colors = MathPalette.themed(onSurface, primary, outline, surface)
        input.mathColors = colors
        result.mathColors = colors
        result.errorTextColor = MaterialColors.getColor(
            result,
            com.google.android.material.R.attr.colorError,
            0xFFB00020.toInt(),
        )
    }

    private companion object {
        const val STATE_INPUT = "calculator_input_state"
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        // shutdown() 而不是 shutdownNow()：让已排队的短保存任务跑完，旋转/重建不丢最近历史。
        historyExecutor.shutdown()
        startupExecutor.shutdownNow()
        super.onDestroy()
    }

}
