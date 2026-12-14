package com.nonvioce.cal.keypad

/**
 * 键面定义（纯 Kotlin，不依赖 Android，可在 JVM 单测里断言行列数）。
 *
 * 分区与排布学 HiPER：8 行 × 5 列 —— 大运算符 / 三角函数 / 变量 / 数字与括号 /
 * 四则 / 清除与提交；`⇧` 提供第二层（一次生效）。配色不在这里决定：
 * [KeyRole] 只表达语义层级，具体色值由 KeypadView 按 MD3 角色解析。
 */
enum class KeyAction {
    CHAR,
    SHIFT,
    FUNCTION,
    FUNCTION_PREFIXED,
    BIG_OP,
    SQRT,
    GROUP,
    POWER,
    SUBST,
    BRACE,
    FRAC,
    COMMA,
    LEFT,
    RIGHT,
    BACKSPACE,
    CLEAR,
    COMMIT,
}

enum class KeyRole {
    /** 数字、变量、括号、常量这类输入字符。 */
    NUMBER,

    /** `+ − × ÷ ^ =` 这类运算符。 */
    OPERATOR,

    /** 函数键与编辑控制键（Σ / sin / ← / ⌫ / CLR …）。 */
    FUNCTION,

    /** 主操作（✓）与激活态的 ⇧。 */
    ACCENT,
}

data class CalcKey(
    val label: String,
    val action: KeyAction,
    val payload: String = "",
    /** FUNCTION_PREFIXED / BIG_OP 用：空串表示留空槽给用户填。 */
    val prefill: List<String> = emptyList(),
    val role: KeyRole = KeyRole.NUMBER,
    /** ⇧ 层；null = 这个键没有第二层。 */
    val shifted: CalcKey? = null,
    /** 变量键用斜体衬线，和运算符区分。 */
    val mathVar: Boolean = false,
    /** 编辑框里显示的名字（与真正送出的 payload 不同时）。批次 0 暂未使用。 */
    val display: String? = null,
)

object CalcKeypad {

    val rows: List<List<CalcKey>> = listOf(
        // 1 大运算符
        listOf(
            CalcKey(
                label = "Σ", action = KeyAction.BIG_OP, payload = "Sum",
                prefill = listOf("n", "1", "Infinity"), role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "∏", action = KeyAction.BIG_OP, payload = "Product",
                    prefill = listOf("n", "1", "Infinity"), role = KeyRole.FUNCTION,
                ),
            ),
            CalcKey(
                label = "d/dx", action = KeyAction.FUNCTION_PREFIXED, payload = "D",
                prefill = listOf("", "x"), role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "∫", action = KeyAction.BIG_OP, payload = "Integrate",
                    prefill = listOf("x"), role = KeyRole.FUNCTION,
                ),
            ),
            CalcKey(
                label = "lim", action = KeyAction.BIG_OP, payload = "Limit",
                prefill = listOf("x", "0"), role = KeyRole.FUNCTION,
            ),
            CalcKey(
                label = "solve", action = KeyAction.FUNCTION_PREFIXED, payload = "Solve",
                prefill = listOf("", "x"), role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "nsolve", action = KeyAction.FUNCTION_PREFIXED, payload = "NSolve",
                    prefill = listOf("", "x"), role = KeyRole.FUNCTION,
                ),
            ),
            CalcKey(
                label = "√", action = KeyAction.SQRT, role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "|x|", action = KeyAction.FUNCTION, payload = "Abs",
                    role = KeyRole.FUNCTION,
                ),
            ),
        ),
        // 2 函数
        listOf(
            CalcKey(
                label = "sin", action = KeyAction.FUNCTION, payload = "Sin",
                role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "asin", action = KeyAction.FUNCTION, payload = "ArcSin",
                    role = KeyRole.FUNCTION,
                ),
            ),
            CalcKey(
                label = "cos", action = KeyAction.FUNCTION, payload = "Cos",
                role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "acos", action = KeyAction.FUNCTION, payload = "ArcCos",
                    role = KeyRole.FUNCTION,
                ),
            ),
            CalcKey(
                label = "tan", action = KeyAction.FUNCTION, payload = "Tan",
                role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "atan", action = KeyAction.FUNCTION, payload = "ArcTan",
                    role = KeyRole.FUNCTION,
                ),
            ),
            CalcKey(
                label = "ln", action = KeyAction.FUNCTION, payload = "Log",
                role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "lg", action = KeyAction.FUNCTION, payload = "Log10",
                    role = KeyRole.FUNCTION,
                ),
            ),
            CalcKey(
                label = "C", action = KeyAction.FUNCTION_PREFIXED, payload = "Binomial",
                prefill = listOf("", ""), role = KeyRole.FUNCTION,
                shifted = CalcKey(
                    label = "P", action = KeyAction.FUNCTION_PREFIXED, payload = "FactorialPower",
                    prefill = listOf("", ""), role = KeyRole.FUNCTION,
                ),
            ),
        ),
        // 3 变量
        listOf(
            CalcKey(
                label = "x", action = KeyAction.CHAR, payload = "x", mathVar = true,
                shifted = CalcKey(
                    label = "=", action = KeyAction.CHAR, payload = "=", role = KeyRole.OPERATOR,
                ),
            ),
            CalcKey(
                label = "y", action = KeyAction.CHAR, payload = "y", mathVar = true,
                shifted = CalcKey(label = "==", action = KeyAction.CHAR, payload = "=="),
            ),
            CalcKey(
                label = "a", action = KeyAction.CHAR, payload = "a", mathVar = true,
                shifted = CalcKey(label = "/.→", action = KeyAction.SUBST),
            ),
            CalcKey(
                label = "t", action = KeyAction.CHAR, payload = "t", mathVar = true,
                shifted = CalcKey(label = ",", action = KeyAction.COMMA),
            ),
            CalcKey(
                label = "n", action = KeyAction.CHAR, payload = "n", mathVar = true,
                shifted = CalcKey(label = "{", action = KeyAction.BRACE),
            ),
        ),
        // 4 数字与括号
        listOf(
            CalcKey(label = "7", action = KeyAction.CHAR, payload = "7"),
            CalcKey(label = "8", action = KeyAction.CHAR, payload = "8"),
            CalcKey(label = "9", action = KeyAction.CHAR, payload = "9"),
            CalcKey(
                label = "(", action = KeyAction.GROUP,
                shifted = CalcKey(label = "i", action = KeyAction.CHAR, payload = "I"),
            ),
            CalcKey(
                label = "e", action = KeyAction.CHAR, payload = "E",
                shifted = CalcKey(label = "π", action = KeyAction.CHAR, payload = "Pi"),
            ),
        ),
        listOf(
            CalcKey(label = "4", action = KeyAction.CHAR, payload = "4"),
            CalcKey(label = "5", action = KeyAction.CHAR, payload = "5"),
            CalcKey(label = "6", action = KeyAction.CHAR, payload = "6"),
            CalcKey(label = "×", action = KeyAction.CHAR, payload = "*", role = KeyRole.OPERATOR),
            CalcKey(label = "/", action = KeyAction.FRAC, role = KeyRole.OPERATOR),
        ),
        listOf(
            CalcKey(label = "1", action = KeyAction.CHAR, payload = "1"),
            CalcKey(label = "2", action = KeyAction.CHAR, payload = "2"),
            CalcKey(label = "3", action = KeyAction.CHAR, payload = "3"),
            CalcKey(label = "+", action = KeyAction.CHAR, payload = "+", role = KeyRole.OPERATOR),
            CalcKey(label = "−", action = KeyAction.CHAR, payload = "-", role = KeyRole.OPERATOR),
        ),
        listOf(
            CalcKey(label = "0", action = KeyAction.CHAR, payload = "0"),
            CalcKey(label = ".", action = KeyAction.CHAR, payload = "."),
            CalcKey(label = "^", action = KeyAction.POWER, role = KeyRole.OPERATOR),
            CalcKey(label = "←", action = KeyAction.LEFT, role = KeyRole.FUNCTION),
            CalcKey(label = "→", action = KeyAction.RIGHT, role = KeyRole.FUNCTION),
        ),
        listOf(
            CalcKey(label = "⇧", action = KeyAction.SHIFT, role = KeyRole.FUNCTION),
            CalcKey(label = "⌫", action = KeyAction.BACKSPACE, role = KeyRole.FUNCTION),
            CalcKey(label = "CLR", action = KeyAction.CLEAR, role = KeyRole.FUNCTION),
            CalcKey(
                label = "ANS", action = KeyAction.CHAR, payload = "%",
                display = "ANS", role = KeyRole.FUNCTION,
            ),
            CalcKey(label = "✓", action = KeyAction.COMMIT, role = KeyRole.ACCENT),
        ),
    )

    /** 结构性自检：任何一行不是 5 列、或总行数不是 8，都算定义写错。 */
    fun validate(): List<String> {
        val problems = mutableListOf<String>()
        if (rows.size != 8) problems += "行数应为 8，实际 ${rows.size}"
        rows.forEachIndexed { r, row ->
            if (row.size != 5) problems += "第 ${r + 1} 行应为 5 列，实际 ${row.size}"
        }
        return problems
    }
}
