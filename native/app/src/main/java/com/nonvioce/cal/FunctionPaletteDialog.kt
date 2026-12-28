package com.nonvioce.cal

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.nonvioce.cal.plugin.ThemePalette
import com.nonvioce.cal.tools.FunctionCatalog
import kotlin.math.roundToInt

/**
 * 函数面板（批次 5 全量；批次 73 修复真机滑不到底）：
 *  · 内容来自 `assets/functions.json`（Dart 源码生成，218 函数 + 8 常量，18+1 组）；
 *  · 搜索支持函数名（大小写不敏感）与中文说明；
 *  · 按组展示；点击函数插入当前槽位（`makeFunction`），点击常量插入字面量。
 *
 * 批次 73：旧实现把固定 360dp 的 ScrollView 塞进 MaterialAlertDialog 的
 * 外层滚动容器里，窗口被软键盘/小屏压矮时内层 ScrollView 吃掉手势但自身
 * 已到底，外层永远滚不到最后一项。改为自建 Dialog：窗口高度受屏幕约束，
 * 列表 ScrollView 用 `height=0 + weight=1` 吃掉剩余高度，底部留 16dp 内边距，
 * 并处理 IME inset + SOFT_INPUT_ADJUST_RESIZE，保证最后一项永远可滚到。
 */
object FunctionPaletteDialog {

    enum class PickKind { FUNCTION, CONSTANT }

    /** 面板占屏幕高度的比例（留出上下边距，避免贴边被系统栏/键盘裁掉）。 */
    private const val DIALOG_HEIGHT_FRACTION = 0.84f

    /** 列表末端留白（dp），防止最后一项贴底/被手势条盖住。 */
    private const val LIST_BOTTOM_PADDING_DP = 16

    fun show(
        activity: Activity,
        palette: ThemePalette? = null,
        catalog: FunctionCatalog? = null,
        onPick: (String, PickKind) -> Unit,
    ) {
        val resolvedCatalog = catalog ?: runCatching {
            FunctionCatalog.fromAssets(activity)
        }.getOrElse { e ->
            android.util.Log.e("FunctionPaletteDialog", "函数目录加载失败", e)
            android.widget.Toast.makeText(activity, "函数列表加载失败", android.widget.Toast.LENGTH_SHORT)
                .show()
            return
        }
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).roundToInt()

        val onSurface = colorOf(
            activity,
            com.google.android.material.R.attr.colorOnSurface,
            Color.BLACK,
        )
        val primary = colorOf(
            activity,
            com.google.android.material.R.attr.colorPrimary,
            0xFF6750A4.toInt(),
        )
        val variant = colorOf(
            activity,
            com.google.android.material.R.attr.colorOnSurfaceVariant,
            0xFF49454F.toInt(),
        )
        val surface = colorOf(
            activity,
            com.google.android.material.R.attr.colorSurface,
            Color.WHITE,
        )

        val p = palette
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
            background = GradientDrawable().apply {
                setColor(p?.surface ?: surface)
                if (p != null && p.outlineWidthDp > 0) setStroke(dp(p.outlineWidthDp), p.outline)
                cornerRadius = dp(12).toFloat()
            }
        }

        val titleView = TextView(activity).apply {
            text = activity.getString(R.string.function_palette_title)
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(p?.onSurface ?: onSurface)
            setPadding(0, 0, 0, dp(8))
        }
        container.addView(
            titleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val search = EditText(activity).apply {
            hint = activity.getString(R.string.function_palette_hint)
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(p?.onSurface ?: onSurface)
            setHintTextColor(p?.hint ?: variant)
        }
        container.addView(
            search,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val countLabel = TextView(activity).apply {
            text = "共 ${resolvedCatalog.functions.size} 个函数 · ${resolvedCatalog.groups.size} 组 · 常量 ${resolvedCatalog.constants.size} 个"
            textSize = 12f
            setTextColor(p?.onSurfaceVariant ?: variant)
            setPadding(0, dp(4), 0, dp(4))
        }
        container.addView(countLabel)

        val scroll = ScrollView(activity).apply {
            if (p != null) setBackgroundColor(p.surface)
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val listHost = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(LIST_BOTTOM_PADDING_DP))
        }
        scroll.addView(
            listHost,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        // height=0 + weight=1：列表吃掉面板的剩余高度，窗口无论多高（含软键盘弹出）
        // 都由内层 ScrollView 自己滚到底，不再依赖 Dialog 外层滚动容器。
        container.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )

        val cancel = TextView(activity).apply {
            text = activity.getString(android.R.string.cancel)
            textSize = 15f
            setTextColor(p?.primary ?: primary)
            setPadding(dp(12), dp(12), dp(4), dp(12))
            gravity = Gravity.END
            setOnClickListener { dialog.dismiss() }
        }
        container.addView(
            cancel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        fun row(title: String, subtitle: String, titleColor: Int): TextView {
            return TextView(activity).apply {
                text = if (subtitle.isEmpty()) title else "$title  —  $subtitle"
                textSize = 15f
                typeface = Typeface.MONOSPACE
                setTextColor(p?.onSurface ?: titleColor)
                setTextIsSelectable(false)
                setPadding(dp(4), dp(10), dp(4), dp(10))
                setOnClickListener {
                    if (title.isNotEmpty()) {
                        onPick(title, PickKind.FUNCTION)
                        dialog.dismiss()
                    }
                }
            }
        }

        fun rebuild(query: String) {
            listHost.removeAllViews()
            val q = query.trim()

            // 常量行做成可点的 —— 它们从键盘上挪走了，得有个地方能按。
            val constants = resolvedCatalog.constants.filter {
                q.isEmpty() || it.name.contains(q, ignoreCase = true) || it.help.contains(q)
            }
            if (constants.isNotEmpty()) {
                listHost.addView(TextView(activity).apply {
                    text = resolvedCatalog.constantGroup.title
                    textSize = 13f
                    setTextColor(p?.primary ?: primary)
                    setPadding(0, dp(8), 0, dp(2))
                })
                for (c in constants) {
                    val tv = row(c.name, c.help, primary)
                    tv.setOnClickListener {
                        onPick(c.name, PickKind.CONSTANT)
                        dialog.dismiss()
                    }
                    listHost.addView(tv)
                }
            }

            val grouped = resolvedCatalog.groupedSearch(q)
            if (grouped.isEmpty() && constants.isEmpty()) {
                listHost.addView(TextView(activity).apply {
                    text = activity.getString(R.string.function_palette_empty)
                    textSize = 15f
                    setTextColor(p?.onSurfaceVariant ?: variant)
                    setPadding(0, dp(16), 0, dp(16))
                })
                return
            }
            for ((group, entries) in grouped) {
                listHost.addView(TextView(activity).apply {
                    text = "${group.title}（${entries.size}）"
                    textSize = 13f
                    setTextColor(p?.primary ?: primary)
                    setPadding(0, dp(12), 0, dp(2))
                })
                for (entry in entries) {
                    listHost.addView(row(entry.name, entry.help, primary))
                }
            }
        }

        rebuild("")
        val handler = Handler(Looper.getMainLooper())
        val pending = Runnable { rebuild(search.text?.toString().orEmpty()) }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                handler.removeCallbacks(pending)
                handler.postDelayed(pending, 120L)
            }
        })

        // IME 弹出时把底部 inset 加到面板 padding 上，ScrollView 随权重收缩，
        // 输入搜索词时依然能滚到最后一项。
        ViewCompat.setOnApplyWindowInsetsListener(container) { view, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(dp(20), dp(12), dp(20), ime.bottom)
            insets
        }

        dialog.setCanceledOnTouchOutside(true)
        dialog.setContentView(container)
        dialog.show()
        dialog.window?.apply {
            val dm = activity.resources.displayMetrics
            val width = (dm.widthPixels * 0.92f).toInt().coerceAtMost(dp(600))
            val height = (dm.heightPixels * DIALOG_HEIGHT_FRACTION).toInt()
                .coerceAtLeast(dp(280))
            setLayout(width, height)
            setGravity(Gravity.CENTER)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
    }

    private fun colorOf(activity: Activity, attr: Int, fallback: Int): Int {
        return try {
            com.google.android.material.color.MaterialColors.getColor(
                activity.window.decorView,
                attr,
                fallback,
            )
        } catch (e: Exception) {
            fallback
        }
    }
}
