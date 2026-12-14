package com.nonvioce.cal

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.roundToInt

/**
 * 函数面板（批次 0：常用函数子集 + 检索）。
 *
 * main 的完整面板会检索 Symja 的 200+ 函数（`kSymjaFunctions`）；原生化时那份表在
 * `lib/symja_functions.dart`，批次 5 再全量移植。这里先保证「能选、能插」的交互闭环。
 */
object FunctionPaletteDialog {

    private val FUNCTIONS: List<Pair<String, String>> = listOf(
        "Abs" to "绝对值",
        "ArcCos" to "反余弦",
        "ArcSin" to "反正弦",
        "ArcTan" to "反正切",
        "Binomial" to "组合数 C(n,k)",
        "Ceiling" to "向上取整",
        "Cos" to "余弦",
        "Cosh" to "双曲余弦",
        "Cot" to "余切",
        "D" to "导数",
        "Det" to "行列式",
        "Exp" to "指数函数 e^x",
        "Factorial" to "阶乘",
        "Factor" to "因式分解",
        "FactorInteger" to "整数分解",
        "Floor" to "向下取整",
        "GCD" to "最大公约数",
        "Integrate" to "积分",
        "LCM" to "最小公倍数",
        "Limit" to "极限",
        "Log" to "自然对数",
        "Log10" to "常用对数",
        "MatrixPower" to "矩阵幂",
        "Max" to "最大值",
        "Min" to "最小值",
        "Mod" to "取模",
        "N" to "数值近似",
        "NSolve" to "数值求解",
        "Power" to "幂",
        "PowerMod" to "模幂",
        "PrimeQ" to "是否素数",
        "Product" to "连乘",
        "RandomInteger" to "随机整数",
        "Root" to "根",
        "Round" to "四舍五入",
        "Sign" to "符号函数",
        "Simplify" to "化简",
        "Sin" to "正弦",
        "Sinh" to "双曲正弦",
        "Solve" to "解方程",
        "Sqrt" to "平方根",
        "Sum" to "求和",
        "Tan" to "正切",
        "Tanh" to "双曲正切",
        "Together" to "通分",
        "Transpose" to "转置",
        "TrigExpand" to "三角展开",
        "TrigReduce" to "三角化简",
        "Truncate" to "截断",
        "Variables" to "变量列表",
    )

    /**
     * [eInk] 为 true 时套用与主界面一致的 E-Ink 规则：白底黑字 + 1dp 黑描边，
     * 强调元素黑底白字。规则照 main 的既定做法，不在这里发明新配色。
     */
    fun show(activity: Activity, eInk: Boolean = false, onPick: (String) -> Unit) {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).roundToInt()

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }

        val search = EditText(activity).apply {
            hint = activity.getString(R.string.function_palette_hint)
            setSingleLine(true)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        }
        container.addView(
            search,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val adapter = object : ArrayAdapter<String>(
            activity,
            android.R.layout.simple_list_item_1,
            FUNCTIONS.map { "${it.first}  —  ${it.second}" },
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent)
                if (eInk) (view as TextView).setTextColor(Color.BLACK)
                return view
            }
        }
        val list = ListView(activity).apply {
            this.adapter = adapter
            if (eInk) {
                setBackgroundColor(Color.WHITE)
                divider = android.graphics.drawable.ColorDrawable(Color.BLACK)
                dividerHeight = dp(1)
            }
        }
        container.addView(
            list,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360)),
        )

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.function_palette_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        var filtered = FUNCTIONS
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim().orEmpty()
                filtered = FUNCTIONS.filter {
                    q.isEmpty() ||
                        it.first.contains(q, ignoreCase = true) ||
                        it.second.contains(q)
                }
                adapter.clear()
                adapter.addAll(filtered.map { "${it.first}  —  ${it.second}" })
                adapter.notifyDataSetChanged()
            }
        })

        list.setOnItemClickListener { _, _, position, _ ->
            filtered.getOrNull(position)?.let {
                onPick(it.first)
                dialog.dismiss()
            }
        }

        if (eInk) {
            container.setBackgroundColor(Color.WHITE)
            search.setTextColor(Color.BLACK)
            search.setHintTextColor(Color.GRAY)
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
        }
    }
}
