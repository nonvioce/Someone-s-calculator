package com.nonvioce.cal.mcpplugin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton

/**
 * 「MCP 服务器」插件工具页。
 *
 * 启停/查询都丢给 [McpServerRuntime] 的后台 IO 线程，结果回到主线程再刷新 UI；
 * 插件主题（E-Ink）下用白底黑字 + 1dp 描边，内置主题下取宿主 MD3 语义色。
 */
class McpServerPageView(private val hostContext: Context) : ScrollView(hostContext) {

    private val appContext: Context = hostContext.applicationContext ?: hostContext
    private val eInk: Boolean = runCatching {
        McpServerRuntime.attachedHost()?.isEInk() == true
    }.getOrDefault(false)

    private lateinit var statusText: TextView
    private lateinit var detailText: TextView
    private lateinit var portInput: EditText
    private lateinit var lanSwitch: Switch
    private lateinit var toggleButton: MaterialButton
    private lateinit var copyButton: MaterialButton
    private lateinit var errorText: TextView
    private var lastStatus = McpServerRuntime.Status(false, 0, null)

    private val primaryText: Int
        get() = if (eInk) Color.BLACK else attrColor(
            com.google.android.material.R.attr.colorOnSurface,
            0xFF1D1B20.toInt(),
        )

    private val secondaryText: Int
        get() = if (eInk) 0xFF444444.toInt() else attrColor(
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            0xFF49454F.toInt(),
        )

    private val accent: Int
        get() = if (eInk) Color.BLACK else attrColor(
            com.google.android.material.R.attr.colorPrimary,
            0xFF6750A4.toInt(),
        )

    private val onAccent: Int
        get() = if (eInk) Color.WHITE else attrColor(
            com.google.android.material.R.attr.colorOnPrimary,
            Color.WHITE,
        )

    private val cardBg: Int
        get() = if (eInk) Color.WHITE else attrColor(
            com.google.android.material.R.attr.colorSurfaceVariant,
            0xFFE7E0EC.toInt(),
        )

    private val outlineColor: Int
        get() = if (eInk) Color.BLACK else attrColor(
            com.google.android.material.R.attr.colorOutline,
            0xFF79747E.toInt(),
        )

    private val errorColor: Int
        get() = if (eInk) Color.BLACK else attrColor(
            com.google.android.material.R.attr.colorError,
            0xFFB3261E.toInt(),
        )

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        val content = LinearLayout(hostContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
        }
        addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        buildContent(content)
        refreshStatus()
    }

    private fun buildContent(content: LinearLayout) {
        content.addView(
            TextView(hostContext).apply {
                text = "MCP 服务器"
                textSize = 18f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(primaryText)
            },
        )
        content.addView(
            TextView(hostContext).apply {
                text = "把计算引擎开放给 AI 客户端。只读 + 求值：对方可以计算、求导、积分、解方程、" +
                    "化简与数值近似，但不能安装插件或写文件。"
                textSize = 13f
                setTextColor(secondaryText)
                setPadding(0, dp(4), 0, dp(12))
            },
        )

        val card = LinearLayout(hostContext).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBackground()
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        statusText = TextView(hostContext).apply {
            text = "已停止"
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(primaryText)
        }
        detailText = TextView(hostContext).apply {
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(secondaryText)
            setTextIsSelectable(true)
            setPadding(0, dp(6), 0, 0)
        }
        card.addView(statusText)
        card.addView(detailText)
        content.addView(
            card,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(12) },
        )

        val portRow = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        portRow.addView(
            TextView(hostContext).apply {
                text = "端口"
                textSize = 14f
                setTextColor(primaryText)
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { rightMargin = dp(12) },
        )
        portInput = EditText(hostContext).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(5))
            textSize = 15f
            setTextColor(primaryText)
            setHintTextColor(secondaryText)
            hint = "默认 8734"
            backgroundTintList = ColorStateList.valueOf(accent)
            setSingleLine(true)
            val saved = McpServerRuntime.savedPort(appContext)
            setText(saved.toString())
            setSelection(text.length)
        }
        portRow.addView(
            portInput,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        content.addView(
            portRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(4) },
        )

        lanSwitch = Switch(hostContext).apply {
            text = "允许局域网访问（监听所有网卡，必须配合令牌鉴权）"
            textSize = 14f
            setTextColor(primaryText)
            isChecked = McpServerRuntime.allowLan(appContext)
            setOnCheckedChangeListener { _, checked ->
                McpServerRuntime.saveAllowLan(appContext, checked)
            }
        }
        content.addView(
            lanSwitch,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) },
        )

        val buttons = LinearLayout(hostContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toggleButton = makeButton("启动").apply {
            setOnClickListener { onToggleClicked() }
        }
        copyButton = makeButton("复制地址").apply {
            setOnClickListener { onCopyClicked() }
        }
        buttons.addView(toggleButton)
        buttons.addView(
            copyButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(10) },
        )
        content.addView(
            buttons,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = dp(8) },
        )

        errorText = TextView(hostContext).apply {
            textSize = 13f
            setTextColor(errorColor)
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(4))
        }
        content.addView(errorText)

        val hints = listOf(
            "· 接入方式：MCP Streamable HTTP（POST /mcp，JSON-RPC 2.0），把连接地址填进支持 MCP 的 AI 客户端，" +
                "并在请求头带 Authorization: Bearer <访问令牌>（或使用 ?token=<访问令牌>）。",
            "· 工具（6 个）：evaluate / differentiate / integrate / solve / simplify / numeric；" +
                "资源：history://recent（最近 100 条求值记录）。",
            "· 表达式用 Giac 语法，例如 integrate(x^2, x)、integrate(x^2, x, 0, 1)、solve(x^2-5*x+6=0, x)、evalf(pi, 20)。",
            "· 后台说明：服务器随 App 进程运行，没有前台服务；App 被系统回收或强行停止后服务会中断，需要重新启动。",
            "· 安全提示：默认只监听本机回环 127.0.0.1，所有 /mcp 与控制请求都必须带启动时生成的随机令牌，" +
                "令牌等同访问凭证，不要泄露；开启「允许局域网访问」后会监听所有网卡，局域网内拿到令牌的客户端都能调用，" +
                "只在可信网络使用，用完点「停止」。",
        )
        for (line in hints) {
            content.addView(
                TextView(hostContext).apply {
                    text = line
                    textSize = 12f
                    setTextColor(secondaryText)
                    setPadding(0, dp(6), 0, 0)
                },
            )
        }
    }

    private fun makeButton(label: String): MaterialButton = MaterialButton(hostContext).apply {
        text = label
        textSize = 14f
        setAllCaps(false)
        cornerRadius = dp(20)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(18), dp(8), dp(18), dp(8))
    }

    private fun cardBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(12).toFloat()
        setColor(cardBg)
        if (eInk) setStroke(dp(1), outlineColor)
    }

    private fun refreshStatus() {
        val host = McpServerRuntime.attachedHost()
        if (host == null) {
            applyStatus(McpServerRuntime.Status(false, 0, "插件尚未就绪"))
            return
        }
        McpServerRuntime.refreshStatusAsync(host) { status ->
            post { applyStatus(status) }
        }
    }

    private fun onToggleClicked() {
        val host = McpServerRuntime.attachedHost() ?: return
        if (lastStatus.running) {
            toggleButton.isEnabled = false
            McpServerRuntime.stopAsync(host) { err ->
                post {
                    toggleButton.isEnabled = true
                    refreshStatus()
                    if (err != null) showError(err) else errorText.visibility = View.GONE
                }
            }
            return
        }
        val port = portInput.text?.toString()?.trim()?.toIntOrNull()
        if (port == null || port !in McpServerRuntime.MIN_PORT..McpServerRuntime.MAX_PORT) {
            showError("端口需在 ${McpServerRuntime.MIN_PORT}..${McpServerRuntime.MAX_PORT} 之间")
            return
        }
        McpServerRuntime.savePort(appContext, port)
        toggleButton.isEnabled = false
        McpServerRuntime.startAsync(host, port) { err ->
            post {
                toggleButton.isEnabled = true
                if (err != null) {
                    Toast.makeText(hostContext, "启动失败：$err", Toast.LENGTH_LONG).show()
                }
                refreshStatus()
            }
        }
    }

    private fun onCopyClicked() {
        if (!lastStatus.running) return
        val text = connectionInfo(lastStatus)
        val clipboard = hostContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("MCP 服务器连接信息", text))
            Toast.makeText(hostContext, "已复制连接地址与访问令牌", Toast.LENGTH_SHORT).show()
        }
    }

    private fun connectionInfo(status: McpServerRuntime.Status): String {
        val sb = StringBuilder()
        sb.append("连接地址（POST /mcp）：\n")
        sb.append(McpNetwork.endpoints(status.port, status.allowLan).joinToString("\n"))
        if (status.token.isNotEmpty()) {
            sb.append("\n访问令牌（Authorization: Bearer）：\n").append(status.token)
        }
        return sb.toString()
    }

    private fun showError(message: String) {
        errorText.visibility = View.VISIBLE
        errorText.text = message
    }

    private fun applyStatus(status: McpServerRuntime.Status) {
        lastStatus = status
        statusText.text = if (status.running) "运行中（端口 ${status.port}）" else "已停止"
        detailText.text = if (status.running) {
            connectionInfo(status)
        } else {
            "还没有启动。选好端口后点「启动」，再把连接地址与访问令牌加到支持 MCP 的 AI 客户端里。"
        }
        lanSwitch.isChecked = if (status.running) status.allowLan else McpServerRuntime.allowLan(appContext)
        lanSwitch.isEnabled = !status.running
        portInput.isEnabled = !status.running
        toggleButton.text = if (status.running) "停止" else "启动"
        toggleButton.backgroundTintList = ColorStateList.valueOf(if (status.running) cardBg else accent)
        toggleButton.setTextColor(if (status.running) primaryText else onAccent)
        copyButton.isEnabled = status.running
        copyButton.alpha = if (status.running) 1f else 0.5f
        copyButton.backgroundTintList = ColorStateList.valueOf(cardBg)
        copyButton.setTextColor(primaryText)
        if (!status.running && !status.error.isNullOrBlank()) {
            showError("上次启动失败：${status.error}")
        } else if (status.running) {
            errorText.visibility = View.GONE
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshStatus()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) refreshStatus()
    }

    private fun attrColor(attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        return try {
            if (hostContext.theme.resolveAttribute(attr, tv, true)) {
                if (tv.resourceId != 0) hostContext.getColor(tv.resourceId) else tv.data
            } else {
                fallback
            }
        } catch (_: Throwable) {
            fallback
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
