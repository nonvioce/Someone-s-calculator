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
import com.nonvioce.cal.parity.functionTemplatePrefill
import com.nonvioce.cal.plugin.ThemePalette
import com.nonvioce.cal.ui.ConsoleActivity
import com.nonvioce.cal.ui.DisplaySpec
import com.nonvioce.cal.ui.EditView
import com.nonvioce.cal.ui.MathPalette
import com.nonvioce.cal.ui.NavRailView
import com.nonvioce.cal.ui.TexView

/**
 * 主计算页（批次 1）。
 *
 *  · 输入区是自绘的结构化编辑器（[EditView] + ExprDoc），键面直接驱动编辑动作；
 *  · 结果区用 [TexView] 画 Symja 的 TeX，解析失败退回纯文本；
 *  · 长结果不缩字号：宽了横向滚、高了纵向滚（沿用 main 的 result_viewport 口径）；
 *  · 插件主题（如 E-Ink）按 ThemePalette 覆盖键面 / 输入区 / 结果区 / 窗口底色。
 */
class CalculatorActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences
    private lateinit var historyStore: SessionHistoryStore
    private var approximate = false
    private var palette: ThemePalette? = null
    private var themeKey = ""
    private var appTheme = AppTheme.DEFAULT
    private var approxDigits = AppSettings.DEFAULT_APPROX_DIGITS

    private lateinit var root: LinearLayout
    private lateinit var display: LinearLayout
    private lateinit var navRail: NavRailView
    private lateinit var input: EditView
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
        val resolved = AppThemes.resolve(this)
        palette = resolved.palette
        themeKey = resolved.storageValue
        approxDigits = AppSettings.approxDigits(this)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_calculator)

        root = findViewById(R.id.root)
        display = findViewById(R.id.display)
        navRail = findViewById(R.id.navRail)
        input = findViewById(R.id.input)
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
        applyTheme()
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
     * · 主题变化（内置主题或插件主题）→ recreate 让整套配色立即生效；
     * · 近似位数变化 → 更新并重新预览当前表达式（立即生效）。
     */
    override fun onResume() {
        super.onResume()
        // 共享 store 已在控制台记录新条目；返回主页面时刷新历史预览。
        updateHistoryPreview()
        if (AppThemes.key(this) != themeKey) {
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
        navRail.setPalette(palette)
        navRail.setCallbacks(
            onToggle = { /* 展开/收起只占顶栏一条，不挤压键盘 */ },
            onPlugins = { startActivity(Intent(this, RegisteredPluginsActivity::class.java)) },
            onConsole = { startActivity(Intent(this, ConsoleActivity::class.java)) },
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
        FunctionPaletteDialog.show(this, palette) { name, kind ->
            when (kind) {
                FunctionPaletteDialog.PickKind.FUNCTION -> input.makeFunction(
                    name,
                    functionTemplatePrefill(name, signatureBook).orEmpty(),
                )
                FunctionPaletteDialog.PickKind.CONSTANT -> input.insertLiteral(name)
            }
            schedulePreview()
        }
    }

    // ------------------------------------------------------------------ 输入

    private fun setupInput() {
        // 键面就是键盘；输入区是自绘的 ExprDoc 编辑器。
        input.onChanged = { schedulePreview() }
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
        keypad.setPages(CalcKeypad.pages, palette) { key -> onKey(key) }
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
        val p = palette
        val variant = p?.onSurface ?: MaterialColors.getColor(
            display,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            Color.BLACK,
        )
        val historyMathColors = result.mathColors
        val historyFontPx = DisplaySpec.HISTORY_SP * resources.displayMetrics.scaledDensity
        val historyErrorColor = p?.error ?: variant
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

    /** 键面显示的符号与 Giac 标识符不同时，输入区用可见符号显示（表达式仍送标识符）。 */
    private fun keyDisplay(payload: String): String? = when (payload) {
        "pi" -> "π"
        "infinity" -> "∞"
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
            KeyAction.FUNCTION -> input.makeFunction(
                key.payload,
                functionTemplatePrefill(key.payload, signatureBook).orEmpty(),
            )
            KeyAction.FUNCTION_PREFIXED -> input.makeFunction(key.payload, key.prefill)
            KeyAction.BIG_OP ->
                input.makeBigOp(
                    key.payload,
                    variable = key.prefill.getOrNull(0)?.ifEmpty { "x" } ?: "x",
                    lower = key.prefill.getOrNull(1).orEmpty(),
                    upper = key.prefill.getOrNull(2).orEmpty(),
                )
            KeyAction.SQRT -> input.makeFunction(
                "sqrt",
                functionTemplatePrefill("sqrt", signatureBook).orEmpty(),
            )
            KeyAction.GROUP -> input.makeGroup()
            KeyAction.BRACE -> input.makeBrace()
            KeyAction.POWER -> input.makePower()
            KeyAction.FRAC -> input.makeFraction()
            KeyAction.COMMA -> if (!input.nextArgument()) input.insertLiteral(",")
            KeyAction.SUBST -> input.insertLiteral(":=")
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
            KeyAction.ANS -> input.insertLiteral("ans")

            KeyAction.SHIFT -> Unit
        }
        schedulePreview()
    }

    /**
     * CLR 长按 reset（对齐 Dart 控制台 reset / SymjaSession.clearAll）：
     * 清空当前表达式与结果、全部用户变量和 `ans`、会话历史，并把空会话落盘。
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
        val expr = input.giacText.trim()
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
                            // 导出失败（超时 / 内核卡死）为 null：跳过保存，不能用空列表覆盖磁盘 defs。
                            val defs = runCatching { SymjaEngine.exportDefsSync() }.getOrNull()
                            if (defs != null) historyStore.save(defs = defs)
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
            setTextColor(palette?.onSurface ?: MaterialColors.getColor(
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
        historyDialog = dialog
        val p = palette ?: return
        dialog.window?.setBackgroundDrawable(
            android.graphics.drawable.GradientDrawable().apply {
                setColor(p.surface)
                if (p.outlineWidthDp > 0) setStroke(dp(p.outlineWidthDp), p.outline)
                cornerRadius = dp(12).toFloat()
            },
        )
        val titleId = resources.getIdentifier("alertTitle", "id", packageName)
        if (titleId != 0) dialog.findViewById<TextView>(titleId)?.setTextColor(p.onSurface)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setTextColor(p.primary)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ 系统栏 / 主题配色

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

    private fun applyTheme() {
        applyMathColors()
        navRail.setPalette(palette)
        val p = palette ?: return
        window.setBackgroundDrawable(ColorDrawable(p.background))
        root.setBackgroundColor(p.background)
        display.setBackgroundColor(p.background)
    }

    /** 自绘视图不吃 XML 的 textColor，颜色必须在代码里喂进去。 */
    private fun applyMathColors() {
        val p = palette
        if (p != null) {
            val colors = MathPalette.fromTheme(p)
            input.mathColors = colors
            result.mathColors = colors
            result.errorTextColor = p.error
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

    /** 批次 89：历史对话框引用，onDestroy 里 dismiss，避免 Activity 销毁后 WindowLeaked。 */
    private var historyDialog: androidx.appcompat.app.AlertDialog? = null

    private companion object {
        const val STATE_INPUT = "calculator_input_state"
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        historyDialog?.dismiss()
        historyDialog = null
        // shutdown() 而不是 shutdownNow()：让已排队的短保存任务跑完，旋转/重建不丢最近历史。
        historyExecutor.shutdown()
        startupExecutor.shutdownNow()
        super.onDestroy()
    }

}
