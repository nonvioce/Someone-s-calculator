package com.nonvioce.cal

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.nonvioce.cal.keypad.CalcKey
import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.keypad.KeypadView

/**
 * 主计算页（批次 0）。
 *
 * 本批只做「键位输入 → Symja 直连 → 结果区」这一条闭环：
 *  · 输入暂用单行/多行 EditText，不是 main 的结构化 2D 编辑器（批次 1 移植 ExprDoc）；
 *  · 结果统一横向滚动、不缩字号（沿用 main 的 result_viewport 口径）；
 *  · E-Ink 覆盖键面 / 结果区 / 窗口底色。
 */
class CalculatorActivity : AppCompatActivity() {

    private lateinit var prefs: android.content.SharedPreferences
    private var approximate = false
    private var eInk = false

    private lateinit var root: LinearLayout
    private lateinit var display: LinearLayout
    private lateinit var toolbar: MaterialToolbar
    private lateinit var input: EditText
    private lateinit var sourceLine: TextView
    private lateinit var result: TextView
    private lateinit var keypadHost: FrameLayout

    private val handler = Handler(Looper.getMainLooper())
    private val previewRunnable = Runnable { evaluate(preview = true) }
    private var seq = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        approximate = prefs.getBoolean(KEY_APPROXIMATE, false)
        eInk = prefs.getBoolean(KEY_EINK, false)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_calculator)

        root = findViewById(R.id.root)
        display = findViewById(R.id.display)
        toolbar = findViewById(R.id.toolbar)
        input = findViewById(R.id.input)
        sourceLine = findViewById(R.id.sourceLine)
        result = findViewById(R.id.result)
        keypadHost = findViewById(R.id.keypadHost)

        setSupportActionBar(toolbar)
        applyInsets()
        applyEInk()
        setupInput()
        setupKeypad()

        // 深色/浅色切换会 recreate（manifest 不拦 uiMode）；恢复出来的表达式要重新求值，
        // 否则结果区会空着。
        if (input.text.isNotEmpty()) evaluate(preview = true)
    }

    // ------------------------------------------------------------------ 菜单

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.calculator, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_approximate)?.title =
            getString(if (approximate) R.string.menu_approximate else R.string.menu_approximate_exact)
        menu.findItem(R.id.action_eink)?.title =
            getString(if (eInk) R.string.menu_eink_on else R.string.menu_eink_off)
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_approximate -> {
            approximate = !approximate
            prefs.edit().putBoolean(KEY_APPROXIMATE, approximate).apply()
            invalidateOptionsMenu()
            evaluate(preview = false)
            true
        }

        R.id.action_functions -> {
            FunctionPaletteDialog.show(this, eInk) { name ->
                insertFunction(name)
                schedulePreview()
            }
            true
        }

        R.id.action_eink -> {
            eInk = !eInk
            prefs.edit().putBoolean(KEY_EINK, eInk).apply()
            recreate()
            true
        }

        else -> super.onOptionsItemSelected(item)
    }

    // ------------------------------------------------------------------ 输入

    private fun setupInput() {
        // 键面就是键盘；软键盘只会挡住键面。
        input.setShowSoftInputOnFocus(false)
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                sourceLine.text = s?.toString().orEmpty().ifEmpty { " " }
                schedulePreview()
            }
        })
    }

    private fun setupKeypad() {
        val keypad = KeypadView(this)
        keypadHost.addView(
            keypad,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        keypad.setKeys(CalcKeypad.rows, eInk) { key -> onKey(key) }
    }

    private fun schedulePreview() {
        handler.removeCallbacks(previewRunnable)
        handler.postDelayed(previewRunnable, 500)
    }

    // ------------------------------------------------------------------ 按键动作

    private fun onKey(key: CalcKey) {
        when (key.action) {
            KeyAction.CHAR -> replaceSelection(key.payload)
            KeyAction.FUNCTION -> insertFunction(key.payload)
            KeyAction.FUNCTION_PREFIXED -> insertPrefixed(key.payload, key.prefill)
            KeyAction.BIG_OP -> insertBigOp(key.payload, key.prefill)
            KeyAction.SQRT -> insertFunction("Sqrt")
            KeyAction.GROUP -> wrapSelection("(", ")")
            KeyAction.BRACE -> wrapSelection("{", "}")
            KeyAction.POWER -> replaceSelection("^")
            KeyAction.FRAC -> replaceSelection("/")
            KeyAction.COMMA -> replaceSelection(", ")
            KeyAction.SUBST -> replaceSelection("/. x -> ")
            KeyAction.LEFT -> moveCursor(-1)
            KeyAction.RIGHT -> moveCursor(1)
            KeyAction.BACKSPACE -> backspace()
            KeyAction.CLEAR -> input.setText("")
            KeyAction.COMMIT -> {
                evaluate(preview = false)
                return
            }

            KeyAction.SHIFT -> Unit
        }
        schedulePreview()
    }

    private fun replaceSelection(text: String) {
        val start = minOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        val end = maxOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        input.text.replace(start, end, text)
        input.setSelection((start + text.length).coerceAtMost(input.text.length))
    }

    private fun insertFunction(name: String) {
        val start = minOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        val end = maxOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        val text = "$name[]"
        input.text.replace(start, end, text)
        // 光标落在 [] 中间，接着打参数。
        input.setSelection((start + name.length + 1).coerceAtMost(input.text.length))
    }

    private fun insertPrefixed(name: String, prefill: List<String>) {
        val start = minOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        val end = maxOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        val text = "$name[${prefill.joinToString(", ")}]"
        input.text.replace(start, end, text)
        val firstEmpty = prefill.indexOfFirst { it.isEmpty() }
        val offset = if (firstEmpty >= 0) {
            name.length + 1 + prefill.take(firstEmpty).sumOf { it.length + 2 }
        } else {
            text.length - 1
        }
        input.setSelection((start + offset).coerceAtMost(input.text.length))
    }

    private fun insertBigOp(kind: String, prefill: List<String>) {
        val variable = prefill.getOrNull(0)?.ifEmpty { "x" } ?: "x"
        val lower = prefill.getOrNull(1).orEmpty()
        val upper = prefill.getOrNull(2).orEmpty()
        val text = when {
            kind == "Limit" ->
                "Limit[Null, $variable -> ${lower.ifEmpty { "0" }}]"
            lower.isNotEmpty() || upper.isNotEmpty() ->
                "$kind[Null, {$variable, ${lower.ifEmpty { "Null" }}, ${upper.ifEmpty { "Null" }}}]"
            else -> "$kind[Null, $variable]"
        }
        val start = minOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        val end = maxOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        input.text.replace(start, end, text)
        // 选中占位的 Null（不是把光标放在它前面）：用户接着打字符是**替换**占位，
        // 而不是拼成 `Integrate[2Null, x]`。
        val bodyStart = start + kind.length + 1
        val bodyEnd = (bodyStart + 4).coerceAtMost(input.text.length)
        input.setSelection(bodyStart, bodyEnd)
    }

    private fun wrapSelection(open: String, close: String) {
        val start = minOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        val end = maxOf(input.selectionStart, input.selectionEnd).coerceAtLeast(0)
        val selected = input.text.substring(start, end)
        val text = open + selected + close
        input.text.replace(start, end, text)
        val caret = if (selected.isEmpty()) start + open.length else start + text.length
        input.setSelection(caret.coerceAtMost(input.text.length))
    }

    private fun backspace() {
        val start = minOf(input.selectionStart, input.selectionEnd)
        val end = maxOf(input.selectionStart, input.selectionEnd)
        when {
            start != end -> input.text.replace(start, end, "")
            start > 0 -> input.text.delete(start - 1, start)
        }
    }

    private fun moveCursor(direction: Int) {
        val caret = (input.selectionStart + direction).coerceIn(0, input.text.length)
        input.setSelection(caret)
    }

    // ------------------------------------------------------------------ 求值

    private fun evaluate(preview: Boolean) {
        val expr = input.text.toString().trim()
        sourceLine.text = expr.ifEmpty { " " }
        if (expr.isEmpty() || expr == "Null") {
            result.text = ""
            return
        }
        handler.removeCallbacks(previewRunnable)
        val request = ++seq
        result.alpha = 0.55f
        SymjaEngine.evaluateAsync(expr, approximate, preview) { r ->
            runOnUiThread {
                if (request != seq || isFinishing) return@runOnUiThread
                result.alpha = 1f
                if (r.ok) {
                    result.setTextColor(textColor(com.google.android.material.R.attr.colorOnSurface))
                    result.text = r.text.orEmpty()
                } else {
                    result.setTextColor(textColor(com.google.android.material.R.attr.colorError))
                    result.text = r.error ?: "未知错误"
                }
            }
        }
    }

    private fun textColor(fallbackAttr: Int): Int {
        if (eInk) return Color.BLACK
        return MaterialColors.getColor(result, fallbackAttr, Color.BLACK)
    }

    // ------------------------------------------------------------------ 系统栏 / E-Ink

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView)
            .isAppearanceLightStatusBars = !night
    }

    private fun applyEInk() {
        if (!eInk) return
        val white = Color.WHITE
        val black = Color.BLACK
        window.setBackgroundDrawable(ColorDrawable(white))
        root.setBackgroundColor(white)
        display.setBackgroundColor(white)
        toolbar.setBackgroundColor(white)
        toolbar.setTitleTextColor(black)
        input.setTextColor(black)
        input.setHintTextColor(Color.GRAY)
        sourceLine.setTextColor(Color.GRAY)
        result.setTextColor(black)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private companion object {
        const val PREFS = "settings"
        const val KEY_APPROXIMATE = "approximate"
        const val KEY_EINK = "eInk"
    }
}
