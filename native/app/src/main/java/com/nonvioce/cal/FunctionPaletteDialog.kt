package com.nonvioce.cal

import android.app.Activity
import android.graphics.Color
import android.graphics.PorterDuff
import android.os.Handler
import android.os.Looper
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.nonvioce.cal.tools.FunctionAvailability
import com.nonvioce.cal.tools.FunctionCatalog
import com.nonvioce.cal.tools.FunctionEntry
import com.nonvioce.cal.tools.FunctionGroup
import kotlin.math.roundToInt

/**
 * 函数面板（批次 5 全量）：
 *  · 内容来自 `assets/functions.json`（Dart 源码生成，218 函数 + 8 常量，18+1 组）；
 *  · 搜索支持函数名（大小写不敏感）与中文说明；
 *  · 按组展示；点击函数插入当前槽位（`makeFunction`），点击常量插入字面量。
 */
object FunctionPaletteDialog {

    enum class PickKind { FUNCTION, CONSTANT }

    fun show(
        activity: Activity,
        eInk: Boolean = false,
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

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }

        val search = EditText(activity).apply {
            hint = activity.getString(R.string.function_palette_hint)
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(if (eInk) Color.BLACK else onSurface)
            setHintTextColor(if (eInk) Color.GRAY else variant)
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
            setTextColor(if (eInk) Color.DKGRAY else variant)
            setPadding(0, dp(4), 0, dp(4))
        }
        container.addView(countLabel)

        val scroll = ScrollView(activity).apply {
            if (eInk) setBackgroundColor(Color.WHITE)
        }
        val listHost = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(
            listHost,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        container.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(360),
            ),
        )

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.function_palette_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        fun row(title: String, subtitle: String, titleColor: Int): TextView {
            return TextView(activity).apply {
                // 批次 56：不支持的函数保留条目，仅在名称后加灰色「（暂不支持）」轻标注。
                val unsupported = title.isNotEmpty() && FunctionAvailability.isUnsupported(title)
                if (unsupported) {
                    val sb = SpannableStringBuilder(title)
                    val start = sb.length
                    sb.append("（暂不支持）")
                    sb.setSpan(
                        ForegroundColorSpan(Color.GRAY),
                        start,
                        sb.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                    if (subtitle.isNotEmpty()) sb.append("  —  $subtitle")
                    text = sb
                } else {
                    text = if (subtitle.isEmpty()) title else "$title  —  $subtitle"
                }
                textSize = 15f
                typeface = Typeface.MONOSPACE
                setTextColor(if (eInk) Color.BLACK else titleColor)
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
                    setTextColor(if (eInk) Color.BLACK else primary)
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
                    setTextColor(if (eInk) Color.BLACK else variant)
                    setPadding(0, dp(16), 0, dp(16))
                })
                return
            }
            for ((group, entries) in grouped) {
                listHost.addView(TextView(activity).apply {
                    text = "${group.title}（${entries.size}）"
                    textSize = 13f
                    setTextColor(if (eInk) Color.BLACK else primary)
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

        if (eInk) {
            container.setBackgroundColor(Color.WHITE)
        }

        dialog.show()

        if (eInk) {
            // 白底 + 1dp 黑描边：与主界面 keypad / 工具栏同一套灰阶规则。
            dialog.window?.setBackgroundDrawable(
                GradientDrawable().apply {
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.BLACK)
                    cornerRadius = dp(12).toFloat()
                },
            )
            val titleId = activity.resources.getIdentifier(
                "alertTitle",
                "id",
                activity.packageName,
            )
            if (titleId != 0) {
                dialog.findViewById<TextView>(titleId)?.setTextColor(Color.BLACK)
            }
            dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.setTextColor(Color.BLACK)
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
