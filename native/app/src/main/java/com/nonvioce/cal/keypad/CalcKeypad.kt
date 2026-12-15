package com.nonvioce.cal.keypad

/**
 * 键面定义（纯 Kotlin，不依赖 Android，可在 JVM 单测里断言行列数）。
 *
 * 结构参考（只读参考，不抄 GPL 代码）：
 *  · HiPER 10.3.3：分区（数字区 / 右侧运算符列 / 顶部功能与编辑键）、
 *    ⇧ 第二功能层（一次生效）、退格与清除在右上角、等号在右下角；
 *  · qalculate-android：多键面分页（Tab 切换）+ 6dp 圆角键帽；
 *  · Calculator-You：右侧固定运算符列（÷ × − + =）+ 退格在右下/右上操作位。
 *
 * 每页固定 8 行 × 5 列：0..3 列为数据/函数区，第 4 列为编辑/运算符列。
 * 配色不在这里决定：[KeyRole] 只表达语义层级，具体色值由 KeypadView 按 MD3 角色解析。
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
    /** 编辑框里显示的名字（与真正送出的 payload 不同时）。 */
    val display: String? = null,
) {
    /** 键 id：页面内唯一，用于结构自检与 UI 测试定位。 */
    val id: String get() = "$label|${action.name}|$payload"
}

/** 一页键面：基本 / 科学。 */
data class KeypadPage(
    val id: String,
    val title: String,
    val rows: List<List<CalcKey>>,
)

/** 键面几何常量（圆角/间距/触控目标）。 */
object KeypadSpec {
    const val ROWS = 8
    const val COLUMNS = 5

    /** 6dp：qalculate KeyDefaults.Shape 圆角、Calculator-You 6sdp 外边距比例。 */
    const val KEY_CORNER_DP = 6
    const val KEY_GAP_DP = 6
    const val OUTER_PADDING_DP = 6

    /** MD3 最小触控目标。 */
    const val KEY_MIN_TOUCH_DP = 48

    /** 分页标签条高度，同样保证 48dp 触控目标。 */
    const val TAB_HEIGHT_DP = 48
}

/**
 * 键面状态（纯 Kotlin）：当前页 + ⇧ 层。
 * ⇧ 只生效一次；切页时清掉 ⇧，避免跨页错层。
 */
class KeypadState(
    val pages: List<KeypadPage>,
    startPage: Int = 0,
) {
    var pageIndex: Int = startPage.coerceIn(0, maxOf(0, pages.lastIndex))
        private set

    var shiftOn: Boolean = false
        private set

    val page: KeypadPage get() = pages[pageIndex]

    fun selectPage(index: Int) {
        pageIndex = index.coerceIn(0, maxOf(0, pages.lastIndex))
        shiftOn = false
    }

    fun toggleShift() {
        shiftOn = !shiftOn
    }

    fun effective(raw: CalcKey): CalcKey =
        if (shiftOn && raw.shifted != null) raw.shifted else raw

    fun consumeShift() {
        shiftOn = false
    }
}

object CalcKeypad {

    private fun k(
        label: String,
        action: KeyAction,
        payload: String = "",
        role: KeyRole = KeyRole.NUMBER,
        prefill: List<String> = emptyList(),
        shifted: CalcKey? = null,
        mathVar: Boolean = false,
        display: String? = null,
    ) = CalcKey(
        label = label,
        action = action,
        payload = payload,
        prefill = prefill,
        role = role,
        shifted = shifted,
        mathVar = mathVar,
        display = display,
    )

    /**
     * 基本键面（8 行 × 5 列）。
     *
     * 批次 9c：两页共享格固定 —— 数字 0–9、`.`、`±`、括号、`√`、`^`、`÷ × − +`、
     * `,`、`%`、`⌫`、`CLR`、`✓` 在基本页与科学页坐标完全一致；科学页只替换
     * 其余非共享格为科学专用键（见 [scientificRows]）。
     * 重复的 `/` 分数线入口已移除：只保留运算符列的 `÷`（FRAC），分式结构化输入仍走
     * [KeyAction.FRAC]；`^`/`/` 仍可由表达式模型接受。
     */
    val basicRows: List<List<CalcKey>> = listOf(
        // 1 顶部编辑区：⇧ + 括号 + ANS + 退格（右上角）
        listOf(
            k("⇧", KeyAction.SHIFT, role = KeyRole.FUNCTION),
            k(
                "(", KeyAction.GROUP,
                shifted = k("{", KeyAction.BRACE, role = KeyRole.FUNCTION),
            ),
            k(")", KeyAction.CHAR, payload = ")"),
            k("ANS", KeyAction.CHAR, payload = "%", role = KeyRole.FUNCTION, display = "ANS"),
            k("⌫", KeyAction.BACKSPACE, role = KeyRole.FUNCTION),
        ),
        // 2 变量行 + 清除（右侧第二行）
        listOf(
            k(
                "x", KeyAction.CHAR, payload = "x", mathVar = true,
                shifted = k("=", KeyAction.CHAR, payload = "=", role = KeyRole.OPERATOR),
            ),
            k(
                "y", KeyAction.CHAR, payload = "y", mathVar = true,
                shifted = k("==", KeyAction.CHAR, payload = "==", role = KeyRole.OPERATOR),
            ),
            k(
                "a", KeyAction.CHAR, payload = "a", mathVar = true,
                shifted = k("/.→", KeyAction.SUBST, role = KeyRole.OPERATOR),
            ),
            k(
                "t", KeyAction.CHAR, payload = "t", mathVar = true,
                shifted = k(",", KeyAction.COMMA),
            ),
            k("CLR", KeyAction.CLEAR, role = KeyRole.FUNCTION),
        ),
        // 3 数字 7 8 9 + 根号 + 除号（唯一的分式入口）
        listOf(
            k("7", KeyAction.CHAR, payload = "7"),
            k("8", KeyAction.CHAR, payload = "8"),
            k("9", KeyAction.CHAR, payload = "9"),
            k(
                "√", KeyAction.SQRT, role = KeyRole.FUNCTION,
                shifted = k("|x|", KeyAction.FUNCTION, payload = "Abs", role = KeyRole.FUNCTION),
            ),
            k("÷", KeyAction.FRAC, role = KeyRole.OPERATOR),
        ),
        // 4 数字 4 5 6 + 幂 + 乘
        listOf(
            k("4", KeyAction.CHAR, payload = "4"),
            k("5", KeyAction.CHAR, payload = "5"),
            k("6", KeyAction.CHAR, payload = "6"),
            k("^", KeyAction.POWER, role = KeyRole.OPERATOR),
            k("×", KeyAction.CHAR, payload = "*", role = KeyRole.OPERATOR),
        ),
        // 5 数字 1 2 3 + 正负号 + 减（原 `/` 分数线格替换为共享 ±，消除与 ÷ 的重复）
        listOf(
            k("1", KeyAction.CHAR, payload = "1"),
            k("2", KeyAction.CHAR, payload = "2"),
            k("3", KeyAction.CHAR, payload = "3"),
            k("±", KeyAction.CHAR, payload = "-", role = KeyRole.OPERATOR),
            k("−", KeyAction.CHAR, payload = "-", role = KeyRole.OPERATOR),
        ),
        // 6 数字 0 . + 常量 e（⇧ π）+ 变量 n（⇧ {）+ 加
        listOf(
            k("0", KeyAction.CHAR, payload = "0"),
            k(".", KeyAction.CHAR, payload = "."),
            k(
                "e", KeyAction.CHAR, payload = "E",
                shifted = k("π", KeyAction.CHAR, payload = "Pi"),
            ),
            k(
                "n", KeyAction.CHAR, payload = "n", mathVar = true,
                shifted = k("{", KeyAction.BRACE, role = KeyRole.FUNCTION),
            ),
            k("+", KeyAction.CHAR, payload = "+", role = KeyRole.OPERATOR),
        ),
        // 7 光标 + 阶乘 + 逗号 + 百分号
        listOf(
            k("←", KeyAction.LEFT, role = KeyRole.FUNCTION),
            k("→", KeyAction.RIGHT, role = KeyRole.FUNCTION),
            k("!", KeyAction.FUNCTION, payload = "Factorial", role = KeyRole.FUNCTION),
            k(",", KeyAction.COMMA),
            k("%", KeyAction.CHAR, payload = "%", role = KeyRole.OPERATOR),
        ),
        // 8 常量/等号 + 提交（右下角，唯一强调键）
        listOf(
            k("π", KeyAction.CHAR, payload = "Pi"),
            k("∞", KeyAction.CHAR, payload = "Infinity"),
            k("=", KeyAction.CHAR, payload = "=", role = KeyRole.OPERATOR),
            k("i", KeyAction.CHAR, payload = "I"),
            k("✓", KeyAction.COMMIT, role = KeyRole.ACCENT),
        ),
    )

    /**
     * 科学键面：与基本页共享的键（数字、`.`、`±`、括号、`√`、`^`、`÷ × − +`、`,`、`%`、
     * `⌫`、`CLR`、`✓`、`⇧`）坐标完全一致；只在非共享格替换为科学专用键
     * （Σ / d/dx / lim / solve / sin / cos / tan / ln / C / |x| / 双曲 / Exp）。
     */
    val scientificRows: List<List<CalcKey>> = listOf(
        listOf(
            k("⇧", KeyAction.SHIFT, role = KeyRole.FUNCTION),
            k(
                "(", KeyAction.GROUP,
                shifted = k("{", KeyAction.BRACE, role = KeyRole.FUNCTION),
            ),
            k(")", KeyAction.CHAR, payload = ")"),
            k(
                "Σ", KeyAction.BIG_OP, payload = "Sum", role = KeyRole.FUNCTION,
                prefill = listOf("n", "1", "Infinity"),
                shifted = k(
                    "∏", KeyAction.BIG_OP, payload = "Product", role = KeyRole.FUNCTION,
                    prefill = listOf("n", "1", "Infinity"),
                ),
            ),
            k("⌫", KeyAction.BACKSPACE, role = KeyRole.FUNCTION),
        ),
        listOf(
            k(
                "d/dx", KeyAction.FUNCTION_PREFIXED, payload = "D", role = KeyRole.FUNCTION,
                prefill = listOf("", "x"),
                shifted = k(
                    "∫", KeyAction.BIG_OP, payload = "Integrate", role = KeyRole.FUNCTION,
                    prefill = listOf("x"),
                ),
            ),
            k(
                "lim", KeyAction.BIG_OP, payload = "Limit", role = KeyRole.FUNCTION,
                prefill = listOf("x", "0"),
            ),
            k(
                "solve", KeyAction.FUNCTION_PREFIXED, payload = "Solve", role = KeyRole.FUNCTION,
                prefill = listOf("", "x"),
                shifted = k(
                    "nsolve", KeyAction.FUNCTION_PREFIXED, payload = "NSolve", role = KeyRole.FUNCTION,
                    prefill = listOf("", "x"),
                ),
            ),
            k(
                "sin", KeyAction.FUNCTION, payload = "Sin", role = KeyRole.FUNCTION,
                shifted = k("asin", KeyAction.FUNCTION, payload = "ArcSin", role = KeyRole.FUNCTION),
            ),
            k("CLR", KeyAction.CLEAR, role = KeyRole.FUNCTION),
        ),
        listOf(
            k("7", KeyAction.CHAR, payload = "7"),
            k("8", KeyAction.CHAR, payload = "8"),
            k("9", KeyAction.CHAR, payload = "9"),
            k(
                "√", KeyAction.SQRT, role = KeyRole.FUNCTION,
                shifted = k("|x|", KeyAction.FUNCTION, payload = "Abs", role = KeyRole.FUNCTION),
            ),
            k("÷", KeyAction.FRAC, role = KeyRole.OPERATOR),
        ),
        listOf(
            k("4", KeyAction.CHAR, payload = "4"),
            k("5", KeyAction.CHAR, payload = "5"),
            k("6", KeyAction.CHAR, payload = "6"),
            k("^", KeyAction.POWER, role = KeyRole.OPERATOR),
            k("×", KeyAction.CHAR, payload = "*", role = KeyRole.OPERATOR),
        ),
        listOf(
            k("1", KeyAction.CHAR, payload = "1"),
            k("2", KeyAction.CHAR, payload = "2"),
            k("3", KeyAction.CHAR, payload = "3"),
            k("±", KeyAction.CHAR, payload = "-", role = KeyRole.OPERATOR),
            k("−", KeyAction.CHAR, payload = "-", role = KeyRole.OPERATOR),
        ),
        listOf(
            k("0", KeyAction.CHAR, payload = "0"),
            k(".", KeyAction.CHAR, payload = "."),
            k(
                "cos", KeyAction.FUNCTION, payload = "Cos", role = KeyRole.FUNCTION,
                shifted = k("acos", KeyAction.FUNCTION, payload = "ArcCos", role = KeyRole.FUNCTION),
            ),
            k(
                "tan", KeyAction.FUNCTION, payload = "Tan", role = KeyRole.FUNCTION,
                shifted = k("atan", KeyAction.FUNCTION, payload = "ArcTan", role = KeyRole.FUNCTION),
            ),
            k("+", KeyAction.CHAR, payload = "+", role = KeyRole.OPERATOR),
        ),
        listOf(
            k(
                "ln", KeyAction.FUNCTION, payload = "Log", role = KeyRole.FUNCTION,
                shifted = k("lg", KeyAction.FUNCTION, payload = "Log10", role = KeyRole.FUNCTION),
            ),
            k(
                "C", KeyAction.FUNCTION_PREFIXED, payload = "Binomial", role = KeyRole.FUNCTION,
                prefill = listOf("", ""),
                shifted = k(
                    "P", KeyAction.FUNCTION_PREFIXED, payload = "FactorialPower",
                    role = KeyRole.FUNCTION, prefill = listOf("", ""),
                ),
            ),
            k(
                "|x|", KeyAction.FUNCTION, payload = "Abs", role = KeyRole.FUNCTION,
            ),
            k(",", KeyAction.COMMA),
            k("%", KeyAction.CHAR, payload = "%", role = KeyRole.OPERATOR),
        ),
        listOf(
            k("Sinh", KeyAction.FUNCTION, payload = "Sinh", role = KeyRole.FUNCTION),
            k("Cosh", KeyAction.FUNCTION, payload = "Cosh", role = KeyRole.FUNCTION),
            k("Tanh", KeyAction.FUNCTION, payload = "Tanh", role = KeyRole.FUNCTION),
            k("Exp", KeyAction.FUNCTION, payload = "Exp", role = KeyRole.FUNCTION),
            k("✓", KeyAction.COMMIT, role = KeyRole.ACCENT),
        ),
    )

    val basicPage = KeypadPage("basic", "基本", basicRows)
    val scientificPage = KeypadPage("scientific", "科学", scientificRows)

    val pages: List<KeypadPage> = listOf(basicPage, scientificPage)

    /** 兼容既有调用与测试：默认键面（基本页）。 */
    val rows: List<List<CalcKey>> get() = basicRows

    /** 结构性自检：所有页必须 8×5、非空、键 id 在本页内唯一、shift 不嵌套。 */
    fun validate(): List<String> {
        val problems = mutableListOf<String>()
        if (pages.isEmpty()) problems += "至少需要一个键面"
        val seenPageIds = mutableSetOf<String>()
        pages.forEachIndexed { pageIndex, page ->
            if (page.id.isBlank() || !seenPageIds.add(page.id)) {
                problems += "第 ${pageIndex + 1} 页 id 为空或重复：${page.id}"
            }
            if (page.title.isBlank()) problems += "第 ${pageIndex + 1} 页标题为空"
            if (page.rows.size != KeypadSpec.ROWS) {
                problems += "页 ${page.id} 行数应为 ${KeypadSpec.ROWS}，实际 ${page.rows.size}"
            }
            val ids = mutableSetOf<String>()
            page.rows.forEachIndexed { r, row ->
                if (row.size != KeypadSpec.COLUMNS) {
                    problems += "页 ${page.id} 第 ${r + 1} 行应为 ${KeypadSpec.COLUMNS} 列，实际 ${row.size}"
                }
                row.forEachIndexed { c, key ->
                    if (key.label.isBlank()) problems += "页 ${page.id} 第 ${r + 1} 行第 ${c + 1} 列标签为空"
                    if (!ids.add(key.id)) {
                        problems += "页 ${page.id} 键 id 重复：${key.id}（第 ${r + 1} 行第 ${c + 1} 列）"
                    }
                    key.shifted?.let { s ->
                        if (s.shifted != null) {
                            problems += "页 ${page.id} 键 ${key.label} 的 shift 层不应再有 shift"
                        }
                        if (s.label.isBlank()) {
                            problems += "页 ${page.id} 键 ${key.label} 的 shift 层标签为空"
                        }
                    }
                }
            }
        }
        return problems
    }
}
