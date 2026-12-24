package com.nonvioce.cal.keypad

/**
 * 自写键位表（纯 Kotlin，不依赖 Android，可在 JVM 单测里直接断言）。
 *
 * 批次 11b：老板确认的单页科学代码键面。
 *  · 单页、无分页、无 ⇧；第二功能全部走长按；
 *  · 次级区 3×5（变量/solve/:=/←/→、n/dx(长按∫)/Σ(长按∏)/lim/i、sin/cos/tan/ln/∞）；
 *  · 主区 4×7（C/π/7/8/9/⌫/CLR、√/^/4/5/6/×/÷、(/[/1/2/3/+/−、ANS/]/,/0/./↵ 跨 2 列）；
 *    方括号短按 `[`/`]`，长按 `{`/`}`（批次 78）；
 *  · 键面按可用高度均分（不再用固定比例写死每格高度），见 [KeypadView]。
 *
 * 配色不在这里决定：[KeyRole] 只表达四层语义（数字 / 运算符 / 函数 / 强调），
 * 具体色值由 [KeypadView] 按 MD3 角色解析。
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
    RESET,
    COMMIT,
    SCIENTIFIC,
    ANS,
}

/** 四层角色：数字 / 运算符 / 函数 / 强调。 */
enum class KeyRole {
    NUMBER,
    OPERATOR,
    FUNCTION,
    ACCENT,
}

/** 一个可选动作：长按菜单与下拉选择键共用。 */
data class KeyChoice(
    val label: String,
    val action: KeyAction,
    val payload: String = "",
    val prefill: List<String> = emptyList(),
)

data class CalcKey(
    val label: String,
    val action: KeyAction,
    val payload: String = "",
    /** FUNCTION_PREFIXED / BIG_OP 用：空串表示留空槽给用户填。 */
    val prefill: List<String> = emptyList(),
    val role: KeyRole = KeyRole.NUMBER,
    /** 选择键的候选动作；点击用当前选中项，长按循环切到下一个候选（变量 x→y→z）。 */
    val choices: List<KeyChoice> = emptyList(),
    /** 长按动作（第二功能）。 */
    val longPress: KeyChoice? = null,
    /** 变量键用斜体衬线。 */
    val mathVar: Boolean = false,
) {
    /** 键 id：页面内唯一，用于结构自检与 UI 测试定位。 */
    val id: String get() = "$label|${action.name}|$payload"
}

/** 一个键在网格里的位置：行、列 + 跨行/跨列。 */
data class KeyPosition(
    val row: Int,
    val col: Int,
    val rowSpan: Int = 1,
    val colSpan: Int = 1,
)

data class KeySlot(val position: KeyPosition, val key: CalcKey)

/**
 * 一个键盘分区：rows×cols 网格。
 * 批次 11b 起格高由 [KeypadView] 按可用高度均分，不再由固定比例推导。
 */
data class KeypadSection(
    val rows: Int,
    val cols: Int,
    val slots: List<KeySlot>,
) {
    /** 按 (row, col) 取键，方便单测逐格核对。 */
    fun keyAt(row: Int, col: Int): CalcKey? =
        slots.firstOrNull { it.position.row == row && it.position.col == col }?.key

    /** 所有键，按行列顺序。 */
    val keys: List<CalcKey>
        get() = slots.sortedWith(compareBy({ it.position.row }, { it.position.col })).map { it.key }

    /** 一行里的键（包含跨列键的起始格、过滤掉已经被左侧跨列占用的位置）。 */
    fun rowKeys(row: Int): List<CalcKey> =
        slots.filter { it.position.row == row }
            .sortedBy { it.position.col }
            .map { it.key }
}

/** 一页键面 = 若干分区纵向堆叠（每个 section 一个网格）。 */
data class KeypadPage(
    val id: String,
    val title: String,
    val sections: List<KeypadSection>,
    val imeEnabled: Boolean = false,
)

/** 键面几何常量（圆角/间距/触控目标）。 */
object KeypadSpec {
    /** 6dp：键帽圆角。 */
    const val KEY_CORNER_DP = 6
    /** 3dp：行列间距。 */
    const val KEY_GAP_DP = 3
    /** 3dp：外边距。 */
    const val OUTER_PADDING_DP = 3
    /** MD3 最小触控目标。 */
    const val KEY_MIN_TOUCH_DP = 48
    /** E-Ink 键帽描边宽度。 */
    const val KEY_STROKE_DP = 1
    /** 兼容常量（单页键面不再显示分页标签条）。 */
    const val TAB_HEIGHT_DP = 48
}

/**
 * 键面行高/所需高度计算（纯 Kotlin，JVM 单测直接覆盖）。
 *
 * 批次 29：可用高度充足时仍按可用高度均分；但任何一行都不得低于
 * [KeypadSpec.KEY_MIN_TOUCH_DP]（48dp），放不下时由 ScrollView 纵向滚动，
 * 不再把键压扁到低于触控目标。
 */
object KeypadLayout {
    fun rowHeightPx(availableH: Int, totalRows: Int, rowGap: Int, minTouch: Int): Float {
        if (totalRows <= 0) return minTouch.toFloat()
        val even = (availableH - rowGap * (totalRows - 1)) / totalRows.toFloat()
        return even.coerceAtLeast(minTouch.toFloat())
    }

    fun requiredHeightPx(
        topStart: Int,
        totalRows: Int,
        rowGap: Int,
        minTouch: Int,
        pad: Int,
    ): Int {
        if (totalRows <= 0) return topStart + pad * 2
        return topStart + totalRows * minTouch + rowGap * (totalRows - 1) + pad * 2
    }
}

/** 键面状态（纯 Kotlin）：单页时索引恒为 0。 */
class KeypadState(
    val pages: List<KeypadPage>,
    startPage: Int = 0,
) {
    var pageIndex: Int = startPage.coerceIn(0, maxOf(0, pages.lastIndex))
        private set

    val page: KeypadPage? get() = pages.getOrNull(pageIndex)

    fun selectPage(index: Int) {
        pageIndex = index.coerceIn(0, maxOf(0, pages.lastIndex))
    }
}

object CalcKeypad {

    private fun k(
        label: String,
        action: KeyAction,
        payload: String = "",
        role: KeyRole = KeyRole.NUMBER,
        prefill: List<String> = emptyList(),
        choices: List<KeyChoice> = emptyList(),
        longPress: KeyChoice? = null,
        mathVar: Boolean = false,
    ) = CalcKey(
        label = label,
        action = action,
        payload = payload,
        prefill = prefill,
        role = role,
        choices = choices,
        longPress = longPress,
        mathVar = mathVar,
    )

    private fun choice(
        label: String,
        action: KeyAction,
        payload: String = "",
        prefill: List<String> = emptyList(),
    ) = KeyChoice(label, action, payload, prefill)

    private fun slot(row: Int, col: Int, key: CalcKey, rowSpan: Int = 1, colSpan: Int = 1) =
        KeySlot(KeyPosition(row, col, rowSpan, colSpan), key)

    // ------------------------------------------------------------------ 键定义

    private fun digit(n: Int) =
        k(n.toString(), KeyAction.CHAR, payload = n.toString(), role = KeyRole.NUMBER)

    val DIGIT_0 = digit(0)
    val DIGIT_1 = digit(1)
    val DIGIT_2 = digit(2)
    val DIGIT_3 = digit(3)
    val DIGIT_4 = digit(4)
    val DIGIT_5 = digit(5)
    val DIGIT_6 = digit(6)
    val DIGIT_7 = digit(7)
    val DIGIT_8 = digit(8)
    val DIGIT_9 = digit(9)
    val DECIMAL = k(".", KeyAction.CHAR, payload = ".", role = KeyRole.NUMBER)

    // 变量键：长按循环 x → y → z。
    val VAR_CYCLE = k(
        "x", KeyAction.CHAR, payload = "x", role = KeyRole.OPERATOR, mathVar = true,
        choices = listOf(
            choice("x", KeyAction.CHAR, "x"),
            choice("y", KeyAction.CHAR, "y"),
            choice("z", KeyAction.CHAR, "z"),
        ),
    )
    /** 变量 n：批次 47 起与 x/y/z 一样长按循环 n → s → t（显示标签跟着切换）。 */
    val VAR_N = k(
        "n", KeyAction.CHAR, payload = "n", role = KeyRole.OPERATOR, mathVar = true,
        choices = listOf(
            choice("n", KeyAction.CHAR, "n"),
            choice("s", KeyAction.CHAR, "s"),
            choice("t", KeyAction.CHAR, "t"),
        ),
    )

    val SOLVE = k(
        "solve", KeyAction.FUNCTION_PREFIXED, payload = "solve", role = KeyRole.FUNCTION,
        prefill = listOf("", "x"),
        longPress = choice("=", KeyAction.CHAR, "="),
    )
    /** `:=` 短按插入 Giac 赋值；长按插入 Giac 清变量模板 `purge(□)`（批次 76）。 */
    val SUBST = k(
        ":=", KeyAction.SUBST, role = KeyRole.OPERATOR,
        longPress = choice("purge", KeyAction.FUNCTION_PREFIXED, "purge", listOf("")),
    )
    val LEFT = k("←", KeyAction.LEFT, role = KeyRole.FUNCTION)
    val RIGHT = k("→", KeyAction.RIGHT, role = KeyRole.FUNCTION)

    /** dx 键长按 = ∫（原独立 ∫ 键的标签/行为/prefill 照旧，收到 dx 下面）。 */
    val DIFFERENTIAL = k(
        "dx", KeyAction.FUNCTION_PREFIXED, payload = "diff", role = KeyRole.FUNCTION,
        prefill = listOf("", "x"),
        longPress = choice("∫", KeyAction.BIG_OP, "integrate", listOf("x")),
    )
    val SUM = k(
        "Σ", KeyAction.BIG_OP, payload = "sum", role = KeyRole.FUNCTION,
        prefill = listOf("n", "1", "infinity"),
        longPress = choice(
            "∏", KeyAction.BIG_OP, "product",
            prefill = listOf("n", "1", "infinity"),
        ),
    )
    val LIMIT = k(
        "lim", KeyAction.BIG_OP, payload = "limit", role = KeyRole.FUNCTION,
        prefill = listOf("x", "0"),
    )
    val IMAGINARY = k("i", KeyAction.CHAR, payload = "i", role = KeyRole.OPERATOR)

    val SIN = k(
        "sin", KeyAction.FUNCTION, payload = "sin", role = KeyRole.FUNCTION,
        longPress = choice("asin", KeyAction.FUNCTION, "asin"),
    )
    val COS = k(
        "cos", KeyAction.FUNCTION, payload = "cos", role = KeyRole.FUNCTION,
        longPress = choice("acos", KeyAction.FUNCTION, "acos"),
    )
    val TAN = k(
        "tan", KeyAction.FUNCTION, payload = "tan", role = KeyRole.FUNCTION,
        longPress = choice("atan", KeyAction.FUNCTION, "atan"),
    )
    val LN = k(
        "ln", KeyAction.FUNCTION, payload = "log", role = KeyRole.FUNCTION,
        longPress = choice("lg", KeyAction.FUNCTION, "log10"),
    )
    val INFINITY = k("∞", KeyAction.CHAR, payload = "infinity", role = KeyRole.OPERATOR)

    val C = k(
        "C", KeyAction.FUNCTION_PREFIXED, payload = "binomial", role = KeyRole.FUNCTION,
        prefill = listOf("", ""),
        longPress = choice(
            "P", KeyAction.FUNCTION_PREFIXED, "perm",
            prefill = listOf("", ""),
        ),
    )
    val PI = k(
        "π", KeyAction.CHAR, payload = "pi", role = KeyRole.OPERATOR,
        longPress = choice("e", KeyAction.CHAR, "e"),
    )
    val SQRT = k(
        "√", KeyAction.SQRT, role = KeyRole.OPERATOR,
        longPress = choice("ⁿ√", KeyAction.FUNCTION_PREFIXED, "surd", listOf("", "2")),
    )
    val POWER = k("^", KeyAction.POWER, role = KeyRole.OPERATOR)
    val OPEN_PAREN = k("(", KeyAction.GROUP, role = KeyRole.OPERATOR)
    /** 批次 78：短按 `[`，长按 `{`（原花括号键移到长按）。 */
    val OPEN_BRACE = k(
        "[", KeyAction.CHAR, payload = "[", role = KeyRole.OPERATOR,
        longPress = choice("{", KeyAction.CHAR, "{"),
    )
    /** 批次 78：短按 `]`，长按 `}`。 */
    val CLOSE_BRACE = k(
        "]", KeyAction.CHAR, payload = "]", role = KeyRole.OPERATOR,
        longPress = choice("}", KeyAction.CHAR, "}"),
    )

    val MULTIPLY = k("×", KeyAction.CHAR, payload = "*", role = KeyRole.OPERATOR)
    val DIVIDE = k("÷", KeyAction.FRAC, role = KeyRole.OPERATOR)
    val PLUS = k("+", KeyAction.CHAR, payload = "+", role = KeyRole.OPERATOR)
    val MINUS = k("−", KeyAction.CHAR, payload = "-", role = KeyRole.OPERATOR)

    val ANS = k("ANS", KeyAction.ANS, role = KeyRole.FUNCTION)
    val COMMA = k(",", KeyAction.COMMA, role = KeyRole.OPERATOR)

    val BACKSPACE = k("⌫", KeyAction.BACKSPACE, role = KeyRole.FUNCTION)
    /** CLR 短按清当前输入；长按 reset（清空变量/历史/当前表达式与结果，语义同控制台 reset）。 */
    val CLEAR_ALL = k(
        "CLR", KeyAction.CLEAR, role = KeyRole.FUNCTION,
        longPress = choice("reset", KeyAction.RESET, "reset"),
    )
    val RETURN = k("↵", KeyAction.COMMIT, role = KeyRole.ACCENT)

    // ------------------------------------------------------------------ 分区（批次 11b 确认稿）

    /** 次级区 3×5。 */
    val secondarySection = KeypadSection(
        rows = 3,
        cols = 5,
        slots = listOf(
            slot(0, 0, VAR_CYCLE), slot(0, 1, SOLVE), slot(0, 2, SUBST),
            slot(0, 3, LEFT), slot(0, 4, RIGHT),
            slot(1, 0, VAR_N), slot(1, 1, DIFFERENTIAL), slot(1, 2, SUM),
            slot(1, 3, LIMIT), slot(1, 4, IMAGINARY),
            slot(2, 0, SIN), slot(2, 1, COS), slot(2, 2, TAN),
            slot(2, 3, LN), slot(2, 4, INFINITY),
        ),
    )

    /** 主区 4×7；RETURN 在第 4 行第 6 列（0 基 col=5）跨 2 列。 */
    val primarySection = KeypadSection(
        rows = 4,
        cols = 7,
        slots = listOf(
            slot(0, 0, C), slot(0, 1, PI),
            slot(0, 2, DIGIT_7), slot(0, 3, DIGIT_8), slot(0, 4, DIGIT_9),
            slot(0, 5, BACKSPACE), slot(0, 6, CLEAR_ALL),
            slot(1, 0, SQRT), slot(1, 1, POWER),
            slot(1, 2, DIGIT_4), slot(1, 3, DIGIT_5), slot(1, 4, DIGIT_6),
            slot(1, 5, MULTIPLY), slot(1, 6, DIVIDE),
            slot(2, 0, OPEN_PAREN), slot(2, 1, OPEN_BRACE),
            slot(2, 2, DIGIT_1), slot(2, 3, DIGIT_2), slot(2, 4, DIGIT_3),
            slot(2, 5, PLUS), slot(2, 6, MINUS),
            slot(3, 0, ANS), slot(3, 1, CLOSE_BRACE),
            slot(3, 2, COMMA), slot(3, 3, DIGIT_0), slot(3, 4, DECIMAL),
            slot(3, 5, RETURN, colSpan = 2),
        ),
    )

    // ------------------------------------------------------------------ 键面

    val scientificPage = KeypadPage(
        id = "scientific",
        title = "科学",
        sections = listOf(secondarySection, primarySection),
    )

    /** 单页科学键面（无分页、无 ⇧）。 */
    val pages: List<KeypadPage> = listOf(scientificPage)

    /** 兼容既有调用与测试：按 section 展开行。 */
    val rows: List<List<CalcKey>>
        get() = scientificPage.sections.flatMap { section ->
            (0 until section.rows).map { r -> section.rowKeys(r) }
        }

    /** 长按循环选择键的下一候选下标（变量 x→y→z→x）。 */
    fun nextCycleIndex(current: Int, count: Int): Int =
        if (count <= 0) 0 else (current + 1) % count

    /** 结构性自检：页面非空、分区网格合法、键位置不越界不重叠、本页 id 唯一。 */
    fun validate(): List<String> {
        val problems = mutableListOf<String>()
        if (pages.isEmpty()) problems += "至少需要一个键面"
        val seenPageIds = mutableSetOf<String>()
        pages.forEachIndexed { pageIndex, page ->
            if (page.id.isBlank() || !seenPageIds.add(page.id)) {
                problems += "第 ${pageIndex + 1} 页 id 为空或重复：${page.id}"
            }
            if (page.title.isBlank()) problems += "第 ${pageIndex + 1} 页标题为空"
            if (page.sections.isEmpty()) problems += "页 ${page.id} 至少需要一个 section"
            val ids = mutableSetOf<String>()
            page.sections.forEachIndexed { sectionIndex, section ->
                val where = "页 ${page.id} 分区 ${sectionIndex + 1}"
                if (section.rows <= 0) problems += "$where 行数必须 >0"
                if (section.cols <= 0) problems += "$where 列数必须 >0"
                if (section.slots.isEmpty()) problems += "$where 不能为空"
                val occupied = mutableMapOf<Pair<Int, Int>, CalcKey>()
                section.slots.forEach { slot ->
                    val p = slot.position
                    val key = slot.key
                    if (p.rowSpan <= 0 || p.colSpan <= 0) {
                        problems += "$where 键 ${key.label} 跨行/跨列必须 >0"
                    }
                    if (p.row < 0 || p.col < 0 ||
                        p.row + p.rowSpan > section.rows ||
                        p.col + p.colSpan > section.cols
                    ) {
                        problems += "$where 键 ${key.label} 超出网格：${p}"
                    }
                    if (key.label.isBlank()) problems += "$where 键标签为空"
                    if (key.choices.any { it.label.isBlank() }) {
                        problems += "$where 键 ${key.label} 的候选项标签为空"
                    }
                    if (key.id.isNotEmpty() && !ids.add(key.id)) {
                        problems += "页 ${page.id} 键 id 重复：${key.id}"
                    }
                    for (r in p.row until p.row + p.rowSpan) {
                        for (c in p.col until p.col + p.colSpan) {
                            val prev = occupied.put(r to c, key)
                            if (prev != null) {
                                problems += "$where 格子 ($r,$c) 被 ${prev.label} 与 ${key.label} 重叠占用"
                            }
                        }
                    }
                }
            }
        }
        return problems
    }
}
