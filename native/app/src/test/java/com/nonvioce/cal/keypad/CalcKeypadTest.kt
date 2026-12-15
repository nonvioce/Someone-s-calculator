package com.nonvioce.cal.keypad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 键面结构的纯 JVM 回归（批次 10 更新：仿 qalculate-android 键位设计）。
 *
 * 覆盖：页/分区尺寸与 aspectRatio、每格坐标与跨列、键动作映射、选择键候选、
 * 长按第二功能、分页状态、几何常量与参考一致；布局渲染手感仍待真机验收。
 */
class CalcKeypadTest {

    private fun labels(section: KeypadSection): List<List<String>> =
        (0 until section.rows).map { r -> section.rowKeys(r).map { it.label } }

    private fun key(page: KeypadPage, label: String): CalcKey =
        page.sections.flatMap { it.slots }.map { it.key }.first { it.label == label }

    @Test
    fun validateHasNoProblems() {
        assertEquals(emptyList<String>(), CalcKeypad.validate())
    }

    @Test
    fun pagesMatchReferenceNamesAndCount() {
        assertTrue("至少需要基本/科学两个键面", CalcKeypad.pages.size >= 2)
        assertEquals(listOf("基本", "科学", "键盘"), CalcKeypad.pages.map { it.title })
        assertEquals(listOf("basic", "scientific", "keyboard"), CalcKeypad.pages.map { it.id })
        assertTrue(CalcKeypad.keyboardPage.imeEnabled)
    }

    @Test
    fun basicPageMatchesQalculateTwoSections() {
        val sections = CalcKeypad.basicPage.sections
        assertEquals(2, sections.size)
        val ext = sections[0]
        assertEquals(2, ext.rows)
        assertEquals(6, ext.cols)
        assertEquals(0.6f, ext.aspectRatio, 0f)
        assertEquals(
            listOf(
                listOf("sin", "cos", "tan", "ln", "π", "%"),
                listOf("X", "=", "(", ")", "^", "√"),
            ),
            labels(ext),
        )

        val numpad = sections[1]
        assertEquals(4, numpad.rows)
        assertEquals(5, numpad.cols)
        assertEquals(0.8f, numpad.aspectRatio, 0f)
        assertEquals(
            listOf(
                listOf("7", "8", "9", "⌫", "CLR"),
                listOf("4", "5", "6", "×", "÷"),
                listOf("1", "2", "3", "+", "−"),
                listOf("0", ".", "E", "↵"),
            ),
            labels(numpad),
        )
    }

    @Test
    fun scientificPageMatchesQalculateAdvancedSections() {
        val sections = CalcKeypad.scientificPage.sections
        assertEquals(2, sections.size)
        val secondary = sections[0]
        assertEquals(3, secondary.rows)
        assertEquals(5, secondary.cols)
        assertEquals(0.5f, secondary.aspectRatio, 0f)
        assertEquals(
            listOf(
                listOf("X", "Y", "Z", "Kilo", "Meter"),
                listOf("∫", "dx", "Σ", "i", "Real"),
                listOf("sin", "cos", "tan", "ln", "∞"),
            ),
            labels(secondary),
        )

        val primary = sections[1]
        assertEquals(4, primary.rows)
        assertEquals(7, primary.cols)
        assertEquals(0.9f, primary.aspectRatio, 0f)
        assertEquals(
            listOf(
                listOf("%", "π", "7", "8", "9", "⌫", "CLR"),
                listOf("√", "^", "4", "5", "6", "×", "÷"),
                listOf("(", ")", "1", "2", "3", "+", "−"),
                listOf("_", "=", "0", ".", "E", "↵"),
            ),
            labels(primary),
        )
    }

    @Test
    fun keyboardPageUsesPrimarySectionWithReferenceAspect() {
        val sections = CalcKeypad.keyboardPage.sections
        assertEquals(1, sections.size)
        assertEquals(4, sections[0].rows)
        assertEquals(7, sections[0].cols)
        assertEquals(0.6f, sections[0].aspectRatio, 0f)
        assertEquals(labels(CalcKeypad.primarySection), labels(sections[0]))
    }

    @Test
    fun returnKeysSpanTwoColumnsAtReferenceCoordinates() {
        // 基本页数字区：第 4 行第 3 列起跨 2 列。
        val basicReturn = CalcKeypad.basicNumpadSection.slots.first { it.key.action == KeyAction.COMMIT }
        assertEquals(KeyPosition(3, 3, 1, 2), basicReturn.position)

        // 高级页/键盘页主区：第 4 行第 5 列起跨 2 列。
        val primaryReturn = CalcKeypad.primarySection.slots.first { it.key.action == KeyAction.COMMIT }
        assertEquals(KeyPosition(3, 5, 1, 2), primaryReturn.position)
    }

    @Test
    fun everySectionCoversItsWholeGridExactlyOnce() {
        for (page in CalcKeypad.pages) {
            for (section in page.sections) {
                val cells = mutableSetOf<Pair<Int, Int>>()
                for (slot in section.slots) {
                    val p = slot.position
                    for (r in p.row until p.row + p.rowSpan) {
                        for (c in p.col until p.col + p.colSpan) {
                            assertTrue("页 ${page.id} 格子 ($r,$c) 重叠", cells.add(r to c))
                        }
                    }
                }
                assertEquals(
                    "页 ${page.id} section 应铺满 ${section.rows}×${section.cols}",
                    section.rows * section.cols,
                    cells.size,
                )
            }
        }
    }

    @Test
    fun eachPageHasUniqueKeyIds() {
        for (page in CalcKeypad.pages) {
            val keys = page.sections.flatMap { it.slots }.map { it.key }
            val ids = keys.map { it.id }
            assertEquals("页 ${page.id} 键 id 不能重复", ids.size, ids.toSet().size)
            assertTrue(keys.all { it.label.isNotBlank() })
        }
    }

    @Test
    fun rolesCoverNumberOperatorSystem() {
        val roles = CalcKeypad.pages.flatMap { page ->
            page.sections.flatMap { it.slots.map { it.key.role } }
        }.toSet()
        assertEquals(setOf(KeyRole.NUMBER, KeyRole.OPERATOR, KeyRole.SYSTEM), roles)
    }

    @Test
    fun actionMappingMatchesDesign() {
        val divideKeys = CalcKeypad.pages.flatMap { page ->
            page.sections.flatMap { it.slots.map { it.key } }.filter { it.action == KeyAction.FRAC }
        }
        assertTrue("÷ 映射到 FRAC（分式）", divideKeys.isNotEmpty())
        assertTrue(divideKeys.all { it.label == "÷" })
        assertEquals(emptyList<String>(), CalcKeypad.validate())

        val basic = CalcKeypad.basicPage
        assertEquals(KeyAction.POWER, key(basic, "^").action)
        assertEquals(KeyAction.SQRT, key(basic, "√").action)
        assertEquals(KeyAction.SCIENTIFIC, key(basic, "E").action)
        assertEquals(KeyAction.COMMIT, key(basic, "↵").action)
        assertEquals(KeyAction.BACKSPACE, key(basic, "⌫").action)
        assertEquals(KeyAction.CLEAR, key(basic, "CLR").action)
        assertEquals("*", key(basic, "×").payload)
        assertEquals("-", key(basic, "−").payload)
        assertEquals("Pi", key(basic, "π").payload)
        assertEquals("Sin", key(basic, "sin").payload)
        assertEquals("Log", key(basic, "ln").payload)

        val scientific = CalcKeypad.scientificPage
        assertEquals("Integrate", key(scientific, "∫").payload)
        assertEquals(KeyAction.BIG_OP, key(scientific, "∫").action)
        assertEquals("D", key(scientific, "dx").payload)
        assertEquals("Sum", key(scientific, "Σ").payload)
        assertEquals("Infinity", key(scientific, "∞").payload)
        assertEquals("I", key(scientific, "i").payload)
    }

    @Test
    fun selectorKeysCarryAllReferenceChoices() {
        val page = CalcKeypad.scientificPage
        val prefix = key(page, "Kilo")
        assertEquals(7, prefix.choices.size)
        assertEquals(
            listOf("Giga", "Mega", "Kilo", "Milli", "Micro", "Nano", "Pico"),
            prefix.choices.map { it.label },
        )
        assertEquals(listOf("G", "M", "k", "m", "µ", "n", "p"), prefix.choices.map { it.payload })

        val units = key(page, "Meter")
        assertEquals(12, units.choices.size)
        assertEquals("Ohm", units.choices[7].label)
        assertEquals("Pa", units.choices[8].payload)

        val complex = key(page, "Real")
        assertEquals(listOf("Abs.", "Arg.", "Real", "Imag.", "Conj."), complex.choices.map { it.label })
        assertEquals(listOf("Abs", "Arg", "Re", "Im", "Conjugate"), complex.choices.map { it.payload })

        val variable = key(CalcKeypad.basicPage, "X")
        assertEquals(listOf("X", "Y", "Z"), variable.choices.map { it.label })
        assertEquals(listOf("x", "y", "z"), variable.choices.map { it.payload })
    }

    @Test
    fun longPressSecondFunctionsMatchDesign() {
        val basic = CalcKeypad.basicPage
        assertEquals("asin", key(basic, "sin").longPress?.label)
        assertEquals("acos", key(basic, "cos").longPress?.label)
        assertEquals("atan", key(basic, "tan").longPress?.label)
        assertEquals("log", key(basic, "ln").longPress?.label)
        assertEquals("Π", key(CalcKeypad.scientificPage, "Σ").longPress?.label)
        assertEquals("!", key(CalcKeypad.scientificPage, "∞").longPress?.label)
        assertNotNull(key(basic, "%").longPress)
        assertNotNull(key(basic, "=").longPress)
    }

    @Test
    fun divisionIsSingleFractionEntryAndNoDuplicateSlashKey() {
        for (page in CalcKeypad.pages) {
            val keys = page.sections.flatMap { it.slots.map { it.key } }
            val fracKeys = keys.filter { it.action == KeyAction.FRAC }
            assertEquals("页 ${page.id} 只能有一个分式/除号入口", 1, fracKeys.size)
            assertEquals("页 ${page.id} 唯一入口应为 ÷", "÷", fracKeys.single().label)
            val slashKeys = keys.filter { it.label == "/" || it.label == "分数" || it.label == "分数线" }
            assertTrue("页 ${page.id} 不应保留重复的分数线键", slashKeys.isEmpty())
        }
    }

    @Test
    fun pageSwitchUpdatesAndClampsIndex() {
        val state = KeypadState(CalcKeypad.pages)
        assertEquals(0, state.pageIndex)
        assertEquals("basic", state.page.id)
        state.selectPage(1)
        assertEquals(1, state.pageIndex)
        assertEquals("scientific", state.page.id)
        state.selectPage(99)
        assertEquals(CalcKeypad.pages.lastIndex, state.pageIndex)
        state.selectPage(-5)
        assertEquals(0, state.pageIndex)
    }

    @Test
    fun keypadMetricsMatchReference() {
        assertTrue("标签条高度必须 ≥48dp", KeypadSpec.TAB_HEIGHT_DP >= 48)
        assertEquals(6, KeypadSpec.KEY_CORNER_DP)
        assertEquals(3, KeypadSpec.KEY_GAP_DP)
        assertEquals(3, KeypadSpec.OUTER_PADDING_DP)
        assertEquals(1, KeypadSpec.KEY_STROKE_DP)
        assertEquals(48, KeypadSpec.KEY_MIN_TOUCH_DP)
    }

    @Test
    fun aspectRatiosMatchReferenceExactly() {
        assertEquals(0.6f, CalcKeypad.basicExtendedSection.aspectRatio, 0f)
        assertEquals(0.8f, CalcKeypad.basicNumpadSection.aspectRatio, 0f)
        assertEquals(0.5f, CalcKeypad.secondarySection.aspectRatio, 0f)
        assertEquals(0.9f, CalcKeypad.scientificPage.sections[1].aspectRatio, 0f)
        assertEquals(0.6f, CalcKeypad.keyboardPage.sections[0].aspectRatio, 0f)
    }

    /**
     * 批次 9c 断言保留，并按新结构更新：
     * 参考设计里 Basic（2×6 + 4×5）与 Advanced/Scientific（3×5 + 4×7）本来就是不同网格，
     * 因此「共有键坐标一致」在新结构里落在共享同一 section 定义的两页
     * （科学页 primary 4×7 与键盘页 primary 4×7）上，逐键比对 section/row/col 与跨列；
     * 同时校验基本页/科学页的共有键仍复用同一批 key.id（标签/动作不因换页漂移）。
     */
    @Test
    fun sharedKeysKeepSameCoordinatesAcrossBasicAndScientificPages() {
        fun positions(page: KeypadPage): Map<String, Pair<Int, KeyPosition>> {
            val out = mutableMapOf<String, Pair<Int, KeyPosition>>()
            page.sections.forEachIndexed { si, section ->
                section.slots.forEach { slot -> out[slot.key.id] = si to slot.position }
            }
            return out
        }

        val scientificPos = positions(CalcKeypad.scientificPage)
        val keyboardPos = positions(CalcKeypad.keyboardPage)
        val shared = mutableListOf<String>()
        for ((id, pos) in scientificPos) {
            val other = keyboardPos[id] ?: continue
            shared += id
            assertEquals("科学/键盘两页共有键 $id 坐标必须一致", pos, other)
        }
        assertTrue("科学/键盘页应共享整块 4×7 主区（27 键）", shared.size == 27)
        assertTrue("共享主区必须包含数字 0–9", (0..9).all { d -> shared.any { it.startsWith("$d|") } })

        // 基本页与科学页的共有键：使用相同 key.id（同一动作定义），不出现同名异义。
        val basicKeys = CalcKeypad.basicPage.sections.flatMap { it.slots.map { it.key } }
        val scientificKeys = CalcKeypad.scientificPage.sections.flatMap { it.slots.map { it.key } }
        val basicIds = basicKeys.associateBy { it.id }
        val common = scientificKeys.map { it.id }.filter { basicIds.containsKey(it) }
        assertTrue("基本/科学页应有共有键（数字/运算符）", common.isNotEmpty())
        for (id in common) {
            val b = basicIds.getValue(id)
            val s = scientificKeys.first { it.id == id }
            assertEquals(b.label, s.label)
            assertEquals(b.action, s.action)
            assertEquals(b.payload, s.payload)
        }
    }

    @Test
    fun allDesignKeysRemainMappedNotDropped() {
        val allLabels = CalcKeypad.pages.flatMap { page ->
            page.sections.flatMap { it.slots.map { it.key.label } }
        }.toSet()
        // 基本页
        for (label in listOf("sin", "cos", "tan", "ln", "π", "%", "X", "=", "(", ")", "^", "√",
            "7", "8", "9", "⌫", "CLR", "4", "5", "6", "×", "÷", "1", "2", "3", "+", "−",
            "0", ".", "E", "↵")) {
            assertTrue("缺少基本页键 $label", allLabels.contains(label))
        }
        // 高级页
        for (label in listOf("X", "Y", "Z", "Kilo", "Meter", "∫", "dx", "Σ", "i", "Real",
            "sin", "cos", "tan", "ln", "∞", "%", "π", "7", "8", "9", "⌫", "CLR", "√", "^",
            "4", "5", "6", "×", "÷", "(", ")", "1", "2", "3", "+", "−", "_", "=", "0", ".", "E", "↵")) {
            assertTrue("缺少高级页键 $label", allLabels.contains(label))
        }
    }
}
