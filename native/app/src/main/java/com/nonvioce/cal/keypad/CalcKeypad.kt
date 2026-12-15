package com.nonvioce.cal.keypad

/**
 * 自写键位表（纯 Kotlin，不依赖 Android，可在 JVM 单测里直接断言）。
 *
 * 设计参数仿照 qalculate-android 的键位设计（只仿设计，不复制源码）：
 *  · 基本键面：顶部 2×6 功能行（aspectRatio 0.6）+ 下方 4×5 数字键盘（aspectRatio 0.8），
 *    底行 RETURN 跨 2 列；
 *  · 科学键面（参考的 Advanced）：3×5 高级区（aspectRatio 0.5）+ 4×7 主键盘（aspectRatio 0.9），
 *    RETURN 跨 2 列；
 *  · 键盘键面（参考的 Keyboard）：4×7 主键盘（aspectRatio 0.6）；
 *  · 键面切换走标签面板形态；键帽 6dp 圆角；键帽间距 3dp（参考 GridLayout）；
 *    每格高度 = 格宽 × section.aspectRatio。
 *
 * 配色不在这里决定：[KeyRole] 只表达语义层级，具体色值由 [KeypadView] 按 MD3 角色解析。
 * 所有键动作映射到既有 [KeyAction] / ExprDoc；设计里新增的 E 科学计数走 [KeyAction.SCIENTIFIC]。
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
    SCIENTIFIC,
}

/** 与参考设计相同的三层角色：数字 / 运算符 / 系统键。 */
enum class KeyRole {
    NUMBER,
    OPERATOR,
    SYSTEM,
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
    /** 选择键的候选动作；非空时点击用当前选中项，长按弹出候选列表。 */
    val choices: List<KeyChoice> = emptyList(),
    /** 长按动作（参考设计的 longClickAction）。 */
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
 * 一个键盘分区：rows×cols 网格、aspectRatio 决定格高（cellHeight = cellWidth × aspectRatio），
 * 与参考的 KeypadSection 同构。
 */
data class KeypadSection(
    val rows: Int,
    val cols: Int,
    val aspectRatio: Float,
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
    /** 6dp：参考键帽圆角。 */
    const val KEY_CORNER_DP = 6
    /** 3dp：参考 Keypad/GridLayout 的行列间距。 */
    const val KEY_GAP_DP = 3
    /** 3dp：参考 Keypad 的外边距。 */
    const val OUTER_PADDING_DP = 3
    /** MD3 最小触控目标（标签条高度使用）。 */
    const val KEY_MIN_TOUCH_DP = 48
    /** E-Ink 键帽描边宽度。 */
    const val KEY_STROKE_DP = 1
    /** 分页标签条高度，同样保证 48dp 触控目标。 */
    const val TAB_HEIGHT_DP = 48
}

/** 键面状态（纯 Kotlin）：当前页。 */
class KeypadState(
    val pages: List<KeypadPage>,
    startPage: Int = 0,
) {
    var pageIndex: Int = startPage.coerceIn(0, maxOf(0, pages.lastIndex))
        private set

    val page: KeypadPage get() = pages[pageIndex]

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

    private fun digit(n: Int) = k(n.toString(), KeyAction.CHAR, payload = n.toString())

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
    val DECIMAL = k(
        ".", KeyAction.CHAR, payload = ".", role = KeyRole.NUMBER,
        longPress = choice("␣", KeyAction.CHAR, " "),
    )

    val SIN = k(
        "sin", KeyAction.FUNCTION, payload = "Sin", role = KeyRole.OPERATOR,
        longPress = choice("asin", KeyAction.FUNCTION, "ArcSin"),
    )
    val COS = k(
        "cos", KeyAction.FUNCTION, payload = "Cos", role = KeyRole.OPERATOR,
        longPress = choice("acos", KeyAction.FUNCTION, "ArcCos"),
    )
    val TAN = k(
        "tan", KeyAction.FUNCTION, payload = "Tan", role = KeyRole.OPERATOR,
        longPress = choice("atan", KeyAction.FUNCTION, "ArcTan"),
    )
    val LN = k(
        "ln", KeyAction.FUNCTION, payload = "Log", role = KeyRole.OPERATOR,
        longPress = choice("log", KeyAction.FUNCTION, "Log10"),
    )
    val PI = k(
        "π", KeyAction.CHAR, payload = "Pi", role = KeyRole.OPERATOR,
        longPress = choice("e", KeyAction.CHAR, "E"),
    )
    val PERCENT = k(
        "%", KeyAction.CHAR, payload = "%", role = KeyRole.OPERATOR,
        longPress = choice("±", KeyAction.CHAR, "-"),
    )
    val VAR_SELECTOR = k(
        "X", KeyAction.CHAR, payload = "x", role = KeyRole.OPERATOR, mathVar = true,
        choices = listOf(
            choice("X", KeyAction.CHAR, "x"),
            choice("Y", KeyAction.CHAR, "y"),
            choice("Z", KeyAction.CHAR, "z"),
        ),
    )
    val EQUALS = k(
        "=", KeyAction.CHAR, payload = "=", role = KeyRole.OPERATOR,
        longPress = choice(",", KeyAction.COMMA),
    )
    val OPEN_PAREN = k(
        "(", KeyAction.GROUP, role = KeyRole.OPERATOR,
        longPress = choice("[", KeyAction.CHAR, "["),
    )
    val CLOSE_PAREN = k(
        ")", KeyAction.CHAR, payload = ")", role = KeyRole.OPERATOR,
        longPress = choice("]", KeyAction.CHAR, "]"),
    )
    val POWER = k("^", KeyAction.POWER, role = KeyRole.OPERATOR)
    val SQRT = k("√", KeyAction.SQRT, role = KeyRole.OPERATOR)

    val BACKSPACE = k("⌫", KeyAction.BACKSPACE, role = KeyRole.SYSTEM)
    val CLEAR_ALL = k("CLR", KeyAction.CLEAR, role = KeyRole.SYSTEM)
    val MULTIPLY = k("×", KeyAction.CHAR, payload = "*", role = KeyRole.OPERATOR)
    val DIVIDE = k("÷", KeyAction.FRAC, role = KeyRole.OPERATOR)
    val PLUS = k("+", KeyAction.CHAR, payload = "+", role = KeyRole.OPERATOR)
    val MINUS = k("−", KeyAction.CHAR, payload = "-", role = KeyRole.OPERATOR)
    val EXPONENT = k("E", KeyAction.SCIENTIFIC, payload = "E", role = KeyRole.OPERATOR)
    val RETURN = k("↵", KeyAction.COMMIT, role = KeyRole.SYSTEM)

    val UNDERSCORE = k("_", KeyAction.CHAR, payload = "_", role = KeyRole.OPERATOR)

    // 高级区 / 科学键
    val VAR_X = k("X", KeyAction.CHAR, payload = "x", role = KeyRole.OPERATOR, mathVar = true)
    val VAR_Y = k("Y", KeyAction.CHAR, payload = "y", role = KeyRole.OPERATOR, mathVar = true)
    val VAR_Z = k("Z", KeyAction.CHAR, payload = "z", role = KeyRole.OPERATOR, mathVar = true)

    val SI_PREFIX = k(
        "Kilo", KeyAction.CHAR, payload = "k", role = KeyRole.OPERATOR,
        choices = listOf(
            choice("Giga", KeyAction.CHAR, "G"),
            choice("Mega", KeyAction.CHAR, "M"),
            choice("Kilo", KeyAction.CHAR, "k"),
            choice("Milli", KeyAction.CHAR, "m"),
            choice("Micro", KeyAction.CHAR, "µ"),
            choice("Nano", KeyAction.CHAR, "n"),
            choice("Pico", KeyAction.CHAR, "p"),
        ),
    )
    val SI_UNITS = k(
        "Meter", KeyAction.CHAR, payload = "m", role = KeyRole.OPERATOR,
        choices = listOf(
            choice("Ampere", KeyAction.CHAR, "A"),
            choice("Gram", KeyAction.CHAR, "g"),
            choice("Joule", KeyAction.CHAR, "J"),
            choice("Kelvin", KeyAction.CHAR, "K"),
            choice("Liter", KeyAction.CHAR, "l"),
            choice("Meter", KeyAction.CHAR, "m"),
            choice("Newton", KeyAction.CHAR, "N"),
            choice("Ohm", KeyAction.CHAR, "Ω"),
            choice("Pascal", KeyAction.CHAR, "Pa"),
            choice("Seconds", KeyAction.CHAR, "s"),
            choice("Volt", KeyAction.CHAR, "V"),
            choice("Watt", KeyAction.CHAR, "W"),
        ),
    )
    val INTEGRAL = k(
        "∫", KeyAction.BIG_OP, payload = "Integrate", role = KeyRole.OPERATOR,
        prefill = listOf("x"),
    )
    val DIFFERENTIAL = k(
        "dx", KeyAction.FUNCTION_PREFIXED, payload = "D", role = KeyRole.OPERATOR,
        prefill = listOf("", "x"),
    )
    val SUM = k(
        "Σ", KeyAction.BIG_OP, payload = "Sum", role = KeyRole.OPERATOR,
        prefill = listOf("n", "1", "Infinity"),
        longPress = choice(
            "Π", KeyAction.BIG_OP, "Product",
            prefill = listOf("n", "1", "Infinity"),
        ),
    )
    val IMAGINARY = k(
        "i", KeyAction.CHAR, payload = "I", role = KeyRole.OPERATOR,
        longPress = choice("∠", KeyAction.CHAR, "∠"),
    )
    val COMPLEX = k(
        "Real", KeyAction.FUNCTION, payload = "Re", role = KeyRole.OPERATOR,
        choices = listOf(
            choice("Abs.", KeyAction.FUNCTION, "Abs"),
            choice("Arg.", KeyAction.FUNCTION, "Arg"),
            choice("Real", KeyAction.FUNCTION, "Re"),
            choice("Imag.", KeyAction.FUNCTION, "Im"),
            choice("Conj.", KeyAction.FUNCTION, "Conjugate"),
        ),
    )
    val INFINITY = k(
        "∞", KeyAction.CHAR, payload = "Infinity", role = KeyRole.OPERATOR,
        longPress = choice("!", KeyAction.FUNCTION, "Factorial"),
    )

    // ------------------------------------------------------------------ 分区（参考设计 1:1 尺寸/比例/坐标）

    /** 参考 basicKeypadSectionExtended：2×6，aspectRatio 0.6。 */
    val basicExtendedSection = KeypadSection(
        rows = 2,
        cols = 6,
        aspectRatio = 0.6f,
        slots = listOf(
            slot(0, 0, SIN), slot(0, 1, COS), slot(0, 2, TAN),
            slot(0, 3, LN), slot(0, 4, PI), slot(0, 5, PERCENT),
            slot(1, 0, VAR_SELECTOR), slot(1, 1, EQUALS), slot(1, 2, OPEN_PAREN),
            slot(1, 3, CLOSE_PAREN), slot(1, 4, POWER), slot(1, 5, SQRT),
        ),
    )

    /** 参考 basicKeypadSectionNumpad：4×5，aspectRatio 0.8，RETURN 跨 2 列。 */
    val basicNumpadSection = KeypadSection(
        rows = 4,
        cols = 5,
        aspectRatio = 0.8f,
        slots = listOf(
            slot(0, 0, DIGIT_7), slot(0, 1, DIGIT_8), slot(0, 2, DIGIT_9),
            slot(0, 3, BACKSPACE), slot(0, 4, CLEAR_ALL),
            slot(1, 0, DIGIT_4), slot(1, 1, DIGIT_5), slot(1, 2, DIGIT_6),
            slot(1, 3, MULTIPLY), slot(1, 4, DIVIDE),
            slot(2, 0, DIGIT_1), slot(2, 1, DIGIT_2), slot(2, 2, DIGIT_3),
            slot(2, 3, PLUS), slot(2, 4, MINUS),
            slot(3, 0, DIGIT_0), slot(3, 1, DECIMAL), slot(3, 2, EXPONENT),
            slot(3, 3, RETURN, colSpan = 2),
        ),
    )

    /** 参考 primaryKeypadSection：4×7；高级页 aspectRatio 0.9，键盘页 0.6。 */
    val primarySection = KeypadSection(
        rows = 4,
        cols = 7,
        aspectRatio = 0.6f,
        slots = listOf(
            slot(0, 0, PERCENT), slot(0, 1, PI),
            slot(0, 2, DIGIT_7), slot(0, 3, DIGIT_8), slot(0, 4, DIGIT_9),
            slot(0, 5, BACKSPACE), slot(0, 6, CLEAR_ALL),
            slot(1, 0, SQRT), slot(1, 1, POWER),
            slot(1, 2, DIGIT_4), slot(1, 3, DIGIT_5), slot(1, 4, DIGIT_6),
            slot(1, 5, MULTIPLY), slot(1, 6, DIVIDE),
            slot(2, 0, OPEN_PAREN), slot(2, 1, CLOSE_PAREN),
            slot(2, 2, DIGIT_1), slot(2, 3, DIGIT_2), slot(2, 4, DIGIT_3),
            slot(2, 5, PLUS), slot(2, 6, MINUS),
            slot(3, 0, UNDERSCORE), slot(3, 1, EQUALS),
            slot(3, 2, DIGIT_0), slot(3, 3, DECIMAL), slot(3, 4, EXPONENT),
            slot(3, 5, RETURN, colSpan = 2),
        ),
    )

    /** 参考 secondaryKeypadSection：3×5，aspectRatio 0.5。 */
    val secondarySection = KeypadSection(
        rows = 3,
        cols = 5,
        aspectRatio = 0.5f,
        slots = listOf(
            slot(0, 0, VAR_X), slot(0, 1, VAR_Y), slot(0, 2, VAR_Z),
            slot(0, 3, SI_PREFIX), slot(0, 4, SI_UNITS),
            slot(1, 0, INTEGRAL), slot(1, 1, DIFFERENTIAL), slot(1, 2, SUM),
            slot(1, 3, IMAGINARY), slot(1, 4, COMPLEX),
            slot(2, 0, SIN), slot(2, 1, COS), slot(2, 2, TAN),
            slot(2, 3, LN), slot(2, 4, INFINITY),
        ),
    )

    // ------------------------------------------------------------------ 键面

    val basicPage = KeypadPage(
        id = "basic",
        title = "基本",
        sections = listOf(basicExtendedSection, basicNumpadSection),
    )

    val scientificPage = KeypadPage(
        id = "scientific",
        title = "科学",
        sections = listOf(
            secondarySection.copy(aspectRatio = 0.5f),
            primarySection.copy(aspectRatio = 0.9f),
        ),
    )

    val keyboardPage = KeypadPage(
        id = "keyboard",
        title = "键盘",
        sections = listOf(primarySection.copy(aspectRatio = 0.6f)),
        imeEnabled = true,
    )

    val pages: List<KeypadPage> = listOf(basicPage, scientificPage, keyboardPage)

    /** 兼容既有调用与测试：默认键面（基本页）。 */
    val rows: List<List<CalcKey>>
        get() = basicPage.sections.flatMap { section ->
            (0 until section.rows).map { r -> section.rowKeys(r) }
        }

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
                if (section.aspectRatio <= 0f) problems += "$where aspectRatio 必须 >0"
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
