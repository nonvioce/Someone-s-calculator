package com.nonvioce.cal.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.nonvioce.cal.AppSettings
import com.nonvioce.cal.AppTheme
import com.nonvioce.cal.AppThemes
import com.nonvioce.cal.R
import com.nonvioce.cal.SymjaEngine
import com.nonvioce.cal.WindowAppearance
import com.nonvioce.cal.parity.FunctionSignatureBook
import com.nonvioce.cal.parity.SessionHistoryStore
import com.nonvioce.cal.parity.consoleParamHint
import com.nonvioce.cal.parity.restoreConsoleTypedHistory
import com.nonvioce.cal.parity.SessionStore
import com.nonvioce.cal.parity.displayMathText
import com.nonvioce.cal.parity.displayMultiplication
import com.nonvioce.cal.tools.CONSOLE_HELP_SECTIONS
import com.nonvioce.cal.tools.ConsoleCommandPlan
import com.nonvioce.cal.tools.ConsoleHelpCommand
import com.nonvioce.cal.tools.ConsoleHelpNote
import com.nonvioce.cal.tools.ConsoleOp
import com.nonvioce.cal.tools.ConsoleSuggestion
import com.nonvioce.cal.tools.FunctionCatalog
import com.nonvioce.cal.tools.FunctionGroup
import com.nonvioce.cal.tools.PlotSampler
import com.nonvioce.cal.tools.applyConsoleSuggestion
import com.nonvioce.cal.tools.buildExplicitSeries
import com.nonvioce.cal.tools.consoleHelpTemplate
import com.nonvioce.cal.tools.consoleHistoryListing
import com.nonvioce.cal.tools.consoleSuggestionsFor
import com.nonvioce.cal.tools.consoleVarsListing
import com.nonvioce.cal.tools.normalizeFunctionCase
import com.nonvioce.cal.tools.planConsoleCommand
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 控制台页（批次 5）。
 *
 * 解析与执行语义来自 flutter-free 的 [ConsoleCore]（与 Dart `lib/console_core.dart`
 * 同口径）；这里只负责渲染与副作用：
 *  · 可滚动输出区（历史条目；help 渲染结构化帮助；错误用 error 色）；
 *  · 输入行 + 历史回翻（↑/↓ 按钮与硬件方向键）；
 *  · 自动补全下拉（最多 6 条，命令优先、函数忽略大小写 + 中文说明）；
 *  · 历史通过 [SessionHistoryStore] 落盘到 `session.json`，启动恢复，上限 200 条淘汰最旧；
 *  · MD3 语义色；E-Ink 下白底黑字 + 1dp 黑描边。
 */
class ConsoleActivity : AppCompatActivity() {

    private var eInk = false
    private var appTheme = AppTheme.DEFAULT
    private lateinit var root: LinearLayout
    private lateinit var outputScroll: ScrollView
    private lateinit var outputHost: LinearLayout
    private lateinit var suggestionsHost: LinearLayout
    private lateinit var paramHintView: TextView
    private lateinit var input: EditText
    private lateinit var promptLabel: TextView
    private var catalog: FunctionCatalog? = null
    private var signatureBook: FunctionSignatureBook = FunctionSignatureBook.EMPTY
    private var historyStore: SessionHistoryStore? = null
    private val plotExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val historyExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val startupExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var startupReady = false
    private var pendingSubmit = false
    private val emptyCatalog: FunctionCatalog by lazy {
        FunctionCatalog(emptyList(), emptyList(), emptyList(), FunctionGroup("constants", "常量", emptyList()))
    }

    private data class UiEntry(
        val input: String,
        val text: String? = null,
        val error: String? = null,
        val isHelp: Boolean = false,
    )

    private val entries = mutableListOf<UiEntry>()
    private val typed = mutableListOf<String>()
    private var recall = -1
    private var suggestions: List<ConsoleSuggestion> = emptyList()
    private var activeDialog: androidx.appcompat.app.AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        appTheme = AppSettings.theme(this)
        AppThemes.apply(this, appTheme)
        super.onCreate(savedInstanceState)
        eInk = appTheme == AppTheme.EINK

        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
        applyInsets()
        renderOutput()
        val hadSavedEntries = savedInstanceState?.getString(STATE_ENTRIES) != null
        savedInstanceState?.let { state ->
            state.getStringArrayList(STATE_TYPED)?.let {
                typed.clear()
                typed.addAll(it)
            }
            recall = state.getInt(STATE_RECALL, -1)
            val text = state.getString(STATE_INPUT_TEXT).orEmpty()
            if (text.isNotEmpty()) setInputText(text)
            state.getString(STATE_ENTRIES)?.let { raw ->
                val restored = decodeEntries(raw)
                if (restored != null) {
                    entries.clear()
                    entries.addAll(restored)
                    renderOutput()
                }
            }
        }
        // 批次 29：assets 目录解析与 session.json 读取都挪到后台线程，主线程只做恢复渲染。
        startupExecutor.execute {
            val loadedCatalog = runCatching { FunctionCatalog.fromAssets(applicationContext) }
                .getOrElse { emptyCatalog }
            val loadedSignatures = runCatching {
                val json = applicationContext.assets.open("function_signatures.json")
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
                FunctionSignatureBook.parse(json)
            }.getOrDefault(FunctionSignatureBook.EMPTY)
            // 与主计算页共用同一进程级 store，避免两边各写一份 session.json 互相覆盖。
            val store = SessionHistoryStore.shared(filesDir)
            val loadedHistory = store.history()
            // 批次 32：defs 恢复放到后台（单条带超时，失败不阻塞其余恢复）。
            val savedDefs = store.savedDefs()
            if (savedDefs.isNotEmpty()) {
                runCatching { SymjaEngine.importDefsSync(savedDefs) }
                    .onFailure { android.util.Log.w("ConsoleActivity", "恢复会话定义失败", it) }
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                catalog = loadedCatalog
                signatureBook = loadedSignatures
                historyStore = store
                if (!hadSavedEntries && entries.isEmpty() && loadedHistory.isNotEmpty()) {
                    for (e in loadedHistory) {
                        entries.add(
                            UiEntry(
                                input = e.input,
                                text = e.text,
                                isHelp = isHelpEntry(e.input, e.text),
                            ),
                        )
                    }
                    renderOutput()
                }
                // 批次 46：重进（无 savedInstanceState）时 typed 为空会让上下键直接失效；
                // 用历史输入按旧→新回填（与 submit 的 typed.add(raw) 同口径），recall 保持 -1。
                if (typed.isEmpty()) {
                    typed.addAll(restoreConsoleTypedHistory(loadedHistory, TYPED_MAX))
                    recall = -1
                }
                startupReady = true
                refreshSuggestions()
                if (pendingSubmit) {
                    pendingSubmit = false
                    submit()
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_TYPED, ArrayList(typed.takeLast(TYPED_MAX)))
        outState.putInt(STATE_RECALL, recall)
        outState.putString(STATE_INPUT_TEXT, rawInputText())
        outState.putString(STATE_ENTRIES, encodeEntries(entries))
    }

    private fun encodeEntries(list: List<UiEntry>): String {
        val bounded = entriesForState(list)
        val arr = JSONArray()
        for (e in bounded) {
            arr.put(
                JSONObject()
                    .put("input", e.input.take(STATE_FIELD_CHAR_LIMIT))
                    .put("text", e.text?.take(STATE_FIELD_CHAR_LIMIT) ?: JSONObject.NULL)
                    .put("error", e.error?.take(STATE_FIELD_CHAR_LIMIT) ?: JSONObject.NULL)
                    .put("help", e.isHelp),
            )
        }
        return arr.toString()
    }

    /** Bundle 有 ~1MB Binder 上限：最多保存最近 N 条、总字符受限，避免 TransactionTooLargeException。 */
    private fun entriesForState(list: List<UiEntry>): List<UiEntry> {
        val selected = mutableListOf<UiEntry>()
        var chars = 0
        for (e in list.takeLast(STATE_ENTRY_SAVE_MAX).asReversed()) {
            val size = e.input.length + (e.text?.length ?: 0) + (e.error?.length ?: 0) + 32
            if (selected.isNotEmpty() && chars + size > STATE_ENTRY_CHAR_BUDGET) break
            selected.add(e)
            chars += size
        }
        selected.reverse()
        return selected
    }

    private fun decodeEntries(raw: String): List<UiEntry>? = try {
        val arr = JSONArray(raw)
        val out = ArrayList<UiEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                UiEntry(
                    input = o.optString("input"),
                    text = if (o.isNull("text")) null else o.optString("text"),
                    error = if (o.isNull("error")) null else o.optString("error"),
                    isHelp = o.optBoolean("help", false),
                ),
            )
        }
        out
    } catch (e: Exception) {
        null
    }

    private fun persistHistory() {
        val store = historyStore ?: return
        historyExecutor.execute {
            val defs = runCatching { SymjaEngine.exportDefsSync() }.getOrDefault(emptyList())
            store.save(defs = defs)
        }
    }

    override fun onResume() {
        super.onResume()
        if (AppSettings.theme(this) != appTheme) recreate()
    }

    // ------------------------------------------------------------------ 构建界面

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (eInk) Color.WHITE else colorSurface())
        }
        setContentView(root)

        val toolbar = MaterialToolbar(this).apply {
            title = "控制台"
            setTitleTextColor(if (eInk) Color.BLACK else colorOnSurface())
            setBackgroundColor(if (eInk) Color.WHITE else colorSurface())
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationIconTint(if (eInk) Color.BLACK else colorOnSurface())
            navigationContentDescription = "返回"
            setNavigationOnClickListener { finish() }
            // 批次 9c：历史记录入口保留在控制台顶栏（图标 + 无障碍描述，无可见文字）。
            val historyItem = menu.add(0, HISTORY_MENU_ID, 0, "历史记录").apply {
                setIcon(R.drawable.ic_action_history)
                setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
            }
            historyItem.icon?.setTint(if (eInk) Color.BLACK else colorOnSurface())
            setOnMenuItemClickListener { item ->
                if (item.itemId == HISTORY_MENU_ID) {
                    showHistoryDialog()
                    true
                } else {
                    false
                }
            }
        }
        root.addView(
            toolbar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                actionBarSize(),
            ),
        )

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(
            body,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
            ).apply { weight = 1f },
        )

        outputScroll = ScrollView(this).apply {
            isFillViewport = true
        }
        outputHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        outputScroll.addView(
            outputHost,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        body.addView(
            outputScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
            ).apply { weight = 1f },
        )

        // 自动补全下拉：贴在输入行上方；为空时 GONE，不挤占输出区。
        suggestionsHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(if (eInk) Color.WHITE else colorSurfaceVariant())
            setPadding(dp(10), dp(2), dp(10), dp(2))
        }
        body.addView(
            suggestionsHost,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // 批次 47：函数参数提示（未闭合 Name[ 时显示签名 + 当前第几个参数 + 示例）。
        paramHintView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            visibility = View.GONE
            setBackgroundColor(if (eInk) Color.WHITE else colorSurfaceVariant())
            setTextColor(if (eInk) Color.BLACK else colorOnSurfaceVariant())
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        body.addView(
            paramHintView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setBackgroundColor(if (eInk) Color.WHITE else colorSurface())
        }
        body.addView(
            inputRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val recallCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val up = tinyButton("↑", "上一条") { recallPrev() }
        val down = tinyButton("↓", "下一条") { recallNext() }
        recallCol.addView(up)
        recallCol.addView(down)
        inputRow.addView(recallCol)

        promptLabel = TextView(this).apply {
            text = "[1]:"
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(if (eInk) Color.BLACK else colorOnSurface())
            setPadding(dp(6), 0, dp(6), 0)
        }
        inputRow.addView(promptLabel)

        input = EditText(this).apply {
            hint = "输入表达式或 help"
            setSingleLine(true)
            textSize = 16f
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            setTextColor(if (eInk) Color.BLACK else colorOnSurface())
            setHintTextColor(if (eInk) Color.GRAY else colorOnSurfaceVariant())
            backgroundTintList = ColorStateList.valueOf(
                if (eInk) Color.BLACK else colorPrimary(),
            )
            setOnEditorActionListener { _, actionId, event ->
                val done = actionId == EditorInfo.IME_ACTION_DONE ||
                    actionId == EditorInfo.IME_ACTION_GO ||
                    actionId == EditorInfo.IME_NULL
                if (done || (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)) {
                    submit()
                    true
                } else {
                    false
                }
            }
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN) {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            recallPrev()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            recallNext()
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val shown = s?.toString().orEmpty()
                    if (shown.contains('*')) {
                        val start = input.selectionStart.coerceIn(0, shown.length)
                        val replaced = displayMultiplication(shown)
                        input.setText(replaced)
                        input.setSelection(start.coerceIn(0, replaced.length))
                        return
                    }
                    refreshSuggestions()
                }
            })
            setOnClickListener { refreshSuggestions() }
        }
        inputRow.addView(
            input,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )

        val send = MaterialButton(this).apply {
            text = "求值"
            setAllCaps(false)
            setTextColor(
                if (eInk) Color.WHITE else colorOf(
                    com.google.android.material.R.attr.colorOnPrimary,
                    Color.WHITE,
                ),
            )
            backgroundTintList = ColorStateList.valueOf(
                if (eInk) Color.BLACK else colorPrimary(),
            )
            cornerRadius = dp(12)
            minWidth = dp(48)
            minHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { submit() }
        }
        inputRow.addView(send)
    }

    private fun tinyButton(label: String, description: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            contentDescription = description
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(if (eInk) Color.BLACK else colorOnSurfaceVariant())
            setPadding(dp(4), dp(1), dp(4), dp(1))
            minWidth = dp(48)
            minHeight = dp(48)
            setOnClickListener { onClick() }
        }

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

    // ------------------------------------------------------------------ 补全

    private fun refreshSuggestions() {
        updateParamHint()
        val cat = catalog
        if (cat == null) {
            suggestions = emptyList()
            renderSuggestions()
            return
        }
        val text = rawInputText()
        val cursor = input.selectionStart.let { if (it < 0) text.length else it }
        val next = consoleSuggestionsFor(text, cursor, cat)
        suggestions = next
        renderSuggestions()
    }

    /** 批次 47：控制台同款函数参数提示；没有未闭合的 `Name[` 时隐藏。 */
    private fun updateParamHint() {
        val text = rawInputText()
        val cursor = input.selectionStart.let { if (it < 0) text.length else it }
        val hint = consoleParamHint(text, cursor, signatureBook)
        if (hint == null) {
            paramHintView.visibility = View.GONE
            return
        }
        val activeColor = if (eInk) Color.BLACK else colorPrimary()
        paramHintView.text = buildParamHintSpannable(hint, activeColor, eInk)
        paramHintView.visibility = View.VISIBLE
    }

    private fun renderSuggestions() {
        suggestionsHost.removeAllViews()
        if (suggestions.isEmpty()) {
            suggestionsHost.visibility = View.GONE
            return
        }
        suggestionsHost.visibility = View.VISIBLE
        for (s in suggestions.take(6)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(48)
                setPadding(0, dp(6), 0, dp(6))
            }
            val name = TextView(this).apply {
                text = s.name
                textSize = 14f
                typeface = Typeface.MONOSPACE
                maxLines = 1
                setTextColor(if (eInk) Color.BLACK else colorPrimary())
                width = dp(140)
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            val desc = TextView(this).apply {
                text = s.desc
                textSize = 12f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(if (eInk) Color.DKGRAY else colorOnSurfaceVariant())
            }
            row.addView(name)
            row.addView(
                desc,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    weight = 1f
                    leftMargin = dp(8)
                },
            )
            row.setOnClickListener { pickSuggestion(s) }
            suggestionsHost.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
    }

    private fun pickSuggestion(s: ConsoleSuggestion) {
        val text = rawInputText()
        val cursor = input.selectionStart.let { if (it < 0) text.length else it }
        val result = applyConsoleSuggestion(text, cursor, s)
        val shown = displayMultiplication(result.text)
        input.setText(shown)
        input.setSelection(result.cursor.coerceIn(0, shown.length))
        input.requestFocus()
        refreshSuggestions()
    }

    // ------------------------------------------------------------------ 历史回翻

    private fun setInputText(text: String) {
        val shown = displayMultiplication(text)
        input.setText(shown)
        input.setSelection(shown.length)
        input.requestFocus()
    }

    /** 输入框显示用 `×`，提交/补全前还原成内部 payload `*`。 */
    private fun rawInputText(): String =
        input.text?.toString().orEmpty().replace('×', '*')

    private fun recallPrev() {
        if (typed.isEmpty()) return
        recall = if (recall < 0) typed.size - 1 else (recall - 1).coerceAtLeast(0)
        setInputText(typed[recall])
    }

    private fun recallNext() {
        if (recall < 0) return
        recall++
        if (recall >= typed.size) {
            recall = -1
            setInputText("")
        } else {
            setInputText(typed[recall])
        }
    }

    // ------------------------------------------------------------------ 提交与执行

    private fun submit() {
        if (!startupReady) {
            // 启动目录/历史还没加载完：先记下这次提交，加载完再按正常流程执行。
            pendingSubmit = true
            return
        }
        val raw = rawInputText().trim()
        if (raw.isEmpty()) return
        if (typed.size >= TYPED_MAX) typed.removeAt(0)
        typed.add(raw)
        recall = -1
        input.setText("")

        // 批次 47：`help <函数名>` 顺带显示签名与示例（未收录时退回普通 help）。
        val helpFn = Regex("^(?:help|\\?)\\s+([A-Za-z][A-Za-z0-9_]*)\\s*$").matchEntire(raw)
        if (helpFn != null) {
            val name = helpFn.groupValues[1]
            val sig = signatureBook.get(name)
            if (sig != null) {
                val lines = mutableListOf<String>()
                val all = if (sig.signatures.isNotEmpty()) sig.signatures else listOf(sig.params)
                for (p in all) lines.add("$name(${p.joinToString(", ")})")
                if (sig.example.isNotBlank()) lines.add("例: ${sig.example}")
                val text = lines.joinToString("\n")
                appendEntry(UiEntry(raw, text = text))
                historyStore?.record(raw, text, 0)
                persistHistory()
                renderOutput()
                return
            }
        }

        val plan = planConsoleCommand(raw, typed = typed)
        if (plan == null) {
            evaluateExpression(raw)
            return
        }
        runPlan(raw, plan)
    }

    private fun evaluateExpression(raw: String) {
        val cat = catalog ?: emptyCatalog
        val normalized = normalizeFunctionCase(raw, cat)
        val approx = AppSettings.prefs(this).getBoolean(AppSettings.KEY_APPROXIMATE, false)
        val digits = AppSettings.approxDigits(this)
        SymjaEngine.evaluateAsync(
            normalized.expr,
            approximate = approx,
            preview = false,
            approxDigits = digits,
        ) { result ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result.ok) {
                    val text = result.text.orEmpty()
                    appendEntry(UiEntry(raw, text = text))
                    historyStore?.record(raw, text, result.elapsedMs)
                    if (normalized.note != null) {
                        appendEntry(UiEntry(raw, text = normalized.note))
                        historyStore?.record(raw, normalized.note, 0)
                    }
                    persistHistory()
                } else {
                    appendEntry(UiEntry(raw, error = result.error ?: "未知错误"))
                    // 失败命令进内存历史（history 对话框显示（失败）），save() 会过滤 null 不落盘。
                    historyStore?.record(raw, null, result.elapsedMs)
                    if (normalized.note != null) {
                        appendEntry(UiEntry(raw, text = normalized.note))
                        historyStore?.record(raw, normalized.note, 0)
                        persistHistory()
                    }
                }
                renderOutput()
            }
        }
    }

    private fun runPlan(raw: String, plan: ConsoleCommandPlan) {
        if (plan.error != null) {
            appendEntry(UiEntry(raw, error = plan.error))
            historyStore?.record(raw, null, 0)
            renderOutput()
            return
        }
        when (plan.op) {
            ConsoleOp.HELP -> {
                appendEntry(UiEntry(raw, text = plan.text, isHelp = true))
                historyStore?.record(raw, plan.text, 0)
                persistHistory()
                renderOutput()
            }

            ConsoleOp.CLEAR_HISTORY -> {
                entries.clear()
                historyStore?.clearHistory()
                persistHistory()
                renderOutput()
            }

            ConsoleOp.CLEAR_VARIABLE -> {
                val name = plan.varName.orEmpty()
                SymjaEngine.clearVariableAsync(name) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        appendEntry(UiEntry(raw, text = plan.text))
                        historyStore?.record(raw, plan.text, 0)
                        persistHistory()
                        renderOutput()
                    }
                }
            }

            ConsoleOp.RESET -> {
                SymjaEngine.clearAllAsync { }
                typed.clear()
                recall = -1
                historyStore?.clearHistory()
                persistHistory()
                entries.clear()
                appendEntry(UiEntry(raw, text = plan.text))
                historyStore?.record(raw, plan.text, 0)
                persistHistory()
                renderOutput()
            }

            ConsoleOp.HISTORY -> {
                appendEntry(UiEntry(raw, text = plan.text ?: consoleHistoryListing(typed)))
                historyStore?.record(raw, plan.text, 0)
                persistHistory()
                renderOutput()
            }

            ConsoleOp.VARS -> {
                SymjaEngine.variablesAsync { vars ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        val text = consoleVarsListing(vars)
                        appendEntry(UiEntry(raw, text = text))
                        historyStore?.record(raw, text, 0)
                        persistHistory()
                        renderOutput()
                    }
                }
            }

            ConsoleOp.OPEN_MCP -> {
                startActivity(android.content.Intent(this, com.nonvioce.cal.SettingsActivity::class.java))
            }

            ConsoleOp.OPEN_SETTINGS -> {
                startActivity(android.content.Intent(this, com.nonvioce.cal.SettingsActivity::class.java))
            }

            ConsoleOp.PLOT -> plot(raw, plan)
            ConsoleOp.N -> {
                val expr = plan.evalExpr.orEmpty()
                SymjaEngine.evaluateAsync(expr, approximate = false, preview = false) { result ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (result.ok) {
                            val text = result.text.orEmpty()
                            appendEntry(UiEntry(raw, text = text))
                            historyStore?.record(raw, text, result.elapsedMs)
                            persistHistory()
                        } else {
                            appendEntry(UiEntry(raw, error = result.error ?: "未知错误"))
                            historyStore?.record(raw, null, result.elapsedMs)
                        }
                        renderOutput()
                    }
                }
            }
        }
    }

    private fun plot(raw: String, plan: ConsoleCommandPlan) {
        val expr = plan.expr.orEmpty()
        plotExecutor.execute {
            val outcome = runCatching {
                val ys = PlotSampler.sampleExplicit(expr, "x", -6.3, 6.3, 240)
                val built = buildExplicitSeries(ys, -6.3, 6.3)
                if (built.points.none { it.isFinite }) {
                    throw IllegalStateException("表达式无法解析或没有可绘制的有限点")
                }
                built
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                outcome.onSuccess { built ->
                    val win = autoPlotWindow(built.segments, equalAspect = false)
                    val view = PlotView(this)
                    view.setPlot(
                        PlotSpec(
                            curves = listOf(
                                PlotCurveData(
                                    label = expr,
                                    colorIndex = 0,
                                    segments = built.segments,
                                ),
                            ),
                            xMin = -6.3,
                            xMax = 6.3,
                            yMin = win.y0,
                            yMax = win.y1,
                        ),
                        plotColors(),
                    )
                    val container = LinearLayout(this).apply {
                        setPadding(dp(12), dp(8), dp(12), dp(8))
                        setBackgroundColor(if (eInk) Color.WHITE else colorSurface())
                        addView(
                            view,
                            LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                dp(320),
                            ),
                        )
                    }
                    val dialog = MaterialAlertDialogBuilder(this)
                        .setTitle("${displayMathText(expr)}  （${built.count} 点）")
                        .setView(container)
                        .setPositiveButton("关闭", null)
                        .create()
                    activeDialog = dialog
                    dialog.show()
                    styleDialog(dialog)
                    appendEntry(UiEntry(raw, text = plan.text))
                    historyStore?.record(raw, plan.text, 0)
                    persistHistory()
                    renderOutput()
                }.onFailure { e ->
                    appendEntry(UiEntry(raw, error = e.message ?: "采样失败"))
                    historyStore?.record(raw, null, 0)
                    renderOutput()
                }
            }
        }
    }

    private fun showInfoDialog(title: String, message: String) {
        val tv = TextView(this).apply {
            text = message
            textSize = 15f
            setTextColor(if (eInk) Color.BLACK else colorOnSurface())
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(tv)
            .setPositiveButton("关闭", null)
            .create()
        dialog.show()
        styleDialog(dialog)
    }

    private fun styleDialog(dialog: androidx.appcompat.app.AlertDialog) {
        if (!eInk) return
        dialog.window?.setBackgroundDrawable(
            GradientDrawable().apply {
                setColor(Color.WHITE)
                setStroke(dp(1), Color.BLACK)
                cornerRadius = dp(12).toFloat()
            },
        )
    }

    // ------------------------------------------------------------------ 渲染输出区

    private fun appendEntry(entry: UiEntry) {
        entries.add(entry)
        while (entries.size > 200) entries.removeAt(0)
    }

    /** 已渲染到 outputHost 的条目快照：正常追加时只增量渲染新条目。 */
    private val renderedEntries = mutableListOf<UiEntry>()

    private fun addEntryView(index: Int, entry: UiEntry) {
        outputHost.addView(entryHeader(index + 1, entry.input))
        when {
            entry.isHelp -> renderHelp()
            entry.error != null -> outputHost.addView(errorRow(entry.error.orEmpty()))
            else -> outputHost.addView(resultRow(entry.text.orEmpty()))
        }
    }

    private fun renderOutput() {
        val canAppend = entries.isNotEmpty() &&
            renderedEntries.isNotEmpty() &&
            entries.size >= renderedEntries.size &&
            entries.indices.take(renderedEntries.size).all { entries[it] === renderedEntries[it] }
        if (!canAppend) {
            outputHost.removeAllViews()
            renderedEntries.clear()
            if (entries.isEmpty()) {
                outputHost.addView(
                    TextView(this).apply {
                        text = "输入表达式开始，或输入 help"
                        textSize = 15f
                        gravity = Gravity.CENTER
                        setTextColor(if (eInk) Color.DKGRAY else colorOnSurfaceVariant())
                        setPadding(0, dp(48), 0, 0)
                    },
                )
            } else {
                for (i in entries.indices) addEntryView(i, entries[i])
                renderedEntries.addAll(entries)
            }
        } else if (entries.size > renderedEntries.size) {
            for (i in renderedEntries.size until entries.size) addEntryView(i, entries[i])
            renderedEntries.addAll(entries.subList(renderedEntries.size, entries.size))
        }
        promptLabel.text = "[${entries.size + 1}]:"
        outputScroll.post {
            outputScroll.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun entryHeader(index: Int, input: String): TextView =
        TextView(this).apply {
            text = "[$index]: ${displayMathText(input)}"
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(if (eInk) Color.BLACK else colorPrimary())
            setTextIsSelectable(true)
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun resultRow(body: String): TextView =
        TextView(this).apply {
            text = displayMathText(body)
            textSize = 16f
            typeface = Typeface.MONOSPACE
            setTextColor(if (eInk) Color.BLACK else colorOnSurface())
            setTextIsSelectable(true)
            setBackgroundColor(if (eInk) Color.WHITE else colorSurface())
            setPadding(0, dp(2), 0, dp(12))
        }

    private fun errorRow(message: String): TextView =
        TextView(this).apply {
            text = "⛔ ${displayMathText(message)}"
            textSize = 14f
            typeface = Typeface.MONOSPACE
            setTextColor(
                if (eInk) Color.BLACK else colorOf(
                    com.google.android.material.R.attr.colorError,
                    0xFFB3261E.toInt(),
                ),
            )
            setTextIsSelectable(true)
            setPadding(0, dp(2), 0, dp(12))
        }

    private fun renderHelp() {
        for (section in CONSOLE_HELP_SECTIONS) {
            outputHost.addView(
                TextView(this).apply {
                    text = section.title
                    textSize = 13f
                    setTextColor(if (eInk) Color.BLACK else colorPrimary())
                    setPadding(0, dp(10), 0, dp(4))
                },
            )
            for (item in section.items) {
                when (item) {
                    is ConsoleHelpCommand -> {
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            minimumHeight = dp(48)
                            setPadding(0, dp(2), 0, dp(2))
                        }
                        val syntax = TextView(this).apply {
                            text = item.syntax
                            textSize = 12f
                            typeface = Typeface.MONOSPACE
                            maxLines = 1
                            ellipsize = android.text.TextUtils.TruncateAt.END
                            setTextColor(if (eInk) Color.BLACK else colorPrimary())
                            width = dp(148)
                        }
                        val desc = TextView(this).apply {
                            text = item.desc
                            textSize = 13f
                            setTextColor(if (eInk) Color.DKGRAY else colorOnSurfaceVariant())
                        }
                        row.addView(syntax)
                        row.addView(
                            desc,
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT)
                                .apply { weight = 1f },
                        )
                        if (!item.hint) {
                            row.setOnClickListener {
                                setInputText(consoleHelpTemplate(item.syntax))
                            }
                        }
                        outputHost.addView(row)
                    }

                    is ConsoleHelpNote -> {
                        outputHost.addView(
                            TextView(this).apply {
                                text = "· ${item.text}"
                                textSize = 13f
                                setTextColor(if (eInk) Color.DKGRAY else colorOnSurfaceVariant())
                                setPadding(dp(8), dp(2), 0, dp(2))
                            },
                        )
                    }
                }
            }
        }
        // 帮助尾部留一点空白，与下一条历史分开。
        outputHost.addView(View(this), LinearLayout.LayoutParams(1, dp(8)))
    }

    private fun isHelpEntry(input: String, text: String?): Boolean =
        (input == "help" || input == "?") && text == "帮助"

    // ------------------------------------------------------------------ 配色（MD3 语义角色 + E-Ink）

    private fun colorOf(attr: Int, fallback: Int): Int = runCatching {
        MaterialColors.getColor(window.decorView, attr, fallback)
    }.getOrDefault(fallback)

    private fun colorSurface(): Int =
        if (eInk) Color.WHITE else colorOf(
            com.google.android.material.R.attr.colorSurface,
            0xFFFEF7FF.toInt(),
        )

    private fun colorSurfaceVariant(): Int =
        if (eInk) Color.WHITE else colorOf(
            com.google.android.material.R.attr.colorSurfaceVariant,
            0xFFE7E0EC.toInt(),
        )

    private fun colorOnSurface(): Int =
        if (eInk) Color.BLACK else colorOf(
            com.google.android.material.R.attr.colorOnSurface,
            0xFF1D1B20.toInt(),
        )

    private fun colorOnSurfaceVariant(): Int =
        if (eInk) 0xFF333333.toInt() else colorOf(
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            0xFF49454F.toInt(),
        )

    private fun colorPrimary(): Int =
        if (eInk) Color.BLACK else colorOf(
            com.google.android.material.R.attr.colorPrimary,
            0xFF6750A4.toInt(),
        )

    private fun plotColors(): ChartColors {
        if (eInk) {
            return ChartColors(
                series = listOf(Color.BLACK, 0xFF555555.toInt(), 0xFF999999.toInt()),
                grid = 0xFFBDBDBD.toInt(),
                label = Color.BLACK,
                stroke = Color.BLACK,
                background = Color.WHITE,
                textOnSeries = listOf(Color.WHITE, Color.WHITE, Color.BLACK),
                eInk = true,
            )
        }
        val primary = colorPrimary()
        return ChartColors(
            series = listOf(primary, colorOf(
                com.google.android.material.R.attr.colorTertiary,
                0xFF7D5260.toInt(),
            )),
            grid = colorOf(
                com.google.android.material.R.attr.colorOutlineVariant,
                0xFFCAC4D0.toInt(),
            ),
            label = colorOnSurfaceVariant(),
            stroke = primary,
            background = colorSurface(),
            textOnSeries = listOf(
                colorOf(com.google.android.material.R.attr.colorOnPrimary, Color.WHITE),
                colorOf(com.google.android.material.R.attr.colorOnTertiary, Color.WHITE),
            ),
            eInk = false,
        )
    }

    private fun actionBarSize(): Int {
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)
        return TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val STATE_TYPED = "console_typed"
        const val STATE_RECALL = "console_recall"
        const val STATE_INPUT_TEXT = "console_input_text"
        const val STATE_ENTRIES = "console_entries"
        const val STATE_ENTRY_SAVE_MAX = 50
        const val STATE_ENTRY_CHAR_BUDGET = 120_000
        const val STATE_FIELD_CHAR_LIMIT = 20_000
        const val TYPED_MAX = 200
        const val HISTORY_MENU_ID = 0x6c616e67
    }

    private fun showHistoryDialog() {
        val entries = historyStore?.history().orEmpty()
        val content = if (entries.isEmpty()) {
            "（无历史）"
        } else {
            entries.takeLast(50).mapIndexed { i, e ->
                val shownInput = displayMathText(e.input)
                val body = e.text?.let { "= ${displayMathText(it)}" } ?: "（失败）"
                "[${entries.size - entries.takeLast(50).size + i + 1}] $shownInput  $body"
            }.joinToString("\n")
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("历史记录")
            .setMessage(content)
            .setPositiveButton("关闭", null)
            .create()
        activeDialog = dialog
        dialog.show()
        if (eInk) {
            dialog.window?.setBackgroundDrawable(
                GradientDrawable().apply {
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

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        plotExecutor.shutdownNow()
        startupExecutor.shutdownNow()
        // 让已排队的历史保存跑完；recreate() 重建时不能丢掉刚记录的条目。
        historyExecutor.shutdown()
        super.onDestroy()
    }
}
