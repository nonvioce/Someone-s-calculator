package com.nonvioce.cal.parity

/**
 * `lib/expr_node.dart` 的 Kotlin 对照实现：结构化表达式文档（一棵树 + 一个光标）。
 *
 * 语义以 Dart 版为唯一标准。这里只做「模型」——不含任何 Android 依赖，
 * 因此可以直接进 JVM 单测，并由 `ParityGoldenTest` 用 Dart 现场生成的 golden
 * 逐条比对（插入、光标移动、进出结构、退格、选区、序列化）。
 *
 * 光标不是字符下标，而是「槽路径 + 槽内偏移」：路径每一跳是
 * （第几个孩子，该孩子的第几个槽）。分式的分子/分母、幂的底/指数、
 * 函数的每个参数、大运算符的 body/variable/lower/upper 都是槽。
 */
class SlotStep(val child: Int, val slot: Int) {
    override fun equals(other: Any?): Boolean =
        other is SlotStep && other.child == child && other.slot == slot

    override fun hashCode(): Int = 31 * child + slot
}

/** 光标位置。空路径 = 根槽；[offset] 是在最终那个槽里的插入位置。 */
class SlotPath(
    val steps: List<SlotStep>,
    val offset: Int,
) {
    /** 是否落在**同一个槽**里（只比路径，不比槽内位置）。 */
    fun sameSlotAs(other: SlotPath): Boolean {
        if (other.steps.size != steps.size) return false
        for (i in steps.indices) {
            if (steps[i].child != other.steps[i].child) return false
            if (steps[i].slot != other.steps[i].slot) return false
        }
        return true
    }

    /** 回到父槽，并把光标停在刚才那个孩子之后。 */
    val parent: SlotPath?
        get() {
            if (steps.isEmpty()) return null
            val last = steps.last()
            return SlotPath(steps.subList(0, steps.size - 1), last.child + 1)
        }

    fun push(child: Int, slot: Int): SlotPath =
        SlotPath(steps + SlotStep(child, slot), 0)

    override fun equals(other: Any?): Boolean {
        if (other !is SlotPath || other.offset != offset) return false
        if (other.steps.size != steps.size) return false
        for (i in steps.indices) {
            if (steps[i].child != other.steps[i].child) return false
            if (steps[i].slot != other.steps[i].slot) return false
        }
        return true
    }

    override fun hashCode(): Int {
        var h = offset
        for (s in steps) h = 31 * h + (31 * s.child + s.slot)
        return h
    }

    fun keyString(): String =
        steps.joinToString(prefix = "[", postfix = "]") { "${it.child}:${it.slot}" } + "@$offset"

    companion object {
        @JvmField val ROOT = SlotPath(emptyList(), 0)
    }
}

/** 选区：**同一个槽里**一段连续的子节点。 */
class SlotRange(
    val path: SlotPath,
    val start: Int,
    val end: Int,
) {
    val isEmpty: Boolean get() = end <= start
}

/** 编辑器文档：持有一棵树和一个光标，并实现所有编辑操作。 */
class ExprDoc {

    val root = Seq()
    var cursor: SlotPath = SlotPath.ROOT
    var selection: SlotRange? = null

    // ------------------------------------------------------------------ 选区

    fun selectNodeAt(path: SlotPath, index: Int) {
        selection = SlotRange(path, index, index + 1)
    }

    fun extendSelectionTo(path: SlotPath, index: Int) {
        val s = selection
        if (s == null || !s.path.sameSlotAs(path)) return
        selection = SlotRange(
            path,
            if (index < s.start) index else s.start,
            if (index + 1 > s.end) index + 1 else s.end,
        )
    }

    fun clearSelection() {
        selection = null
    }

    val selectedNodes: List<Node>
        get() {
            val s = selection
            if (s == null || s.isEmpty) return emptyList()
            val children = slotAt(s.path).children
            val from = s.start.coerceIn(0, children.size)
            val to = s.end.coerceIn(0, children.size)
            return children.subList(from, to).toList()
        }

    /** 选区的 Giac 文本（复制到剪贴板的内容）。 */
    val selectionText: String
        get() = GiacSerializer.serializeSeq(Seq(selectedNodes.toMutableList()))

    /** 删掉选区，光标落到选区起点。 */
    fun deleteSelection() {
        val s = selection ?: return
        if (s.isEmpty) return
        val children = slotAt(s.path).children
        val from = s.start.coerceIn(0, children.size)
        val to = s.end.coerceIn(0, children.size)
        children.subList(from, to).clear()
        cursor = SlotPath(s.path.steps, from)
        selection = null
    }

    /** 在光标处插入一串节点（粘贴用），插完光标落在它们之后。 */
    fun insertNodesAtCursor(nodes: List<Node>) {
        if (nodes.isEmpty()) return
        val seq = current
        val at = cursor.offset.coerceIn(0, seq.children.size)
        seq.children.addAll(at, nodes)
        cursor = SlotPath(cursor.steps, at + nodes.size)
        selection = null
    }

    // ------------------------------------------------------------------ 取槽

    /** 严格校验槽路径每一跳都存在（供持久化解码使用，越界路径直接判无效）。 */
    fun isValidSlotPath(path: SlotPath): Boolean {
        var seq = root
        for (step in path.steps) {
            if (step.child < 0 || step.child >= seq.children.size) return false
            val slots = slotsOf(seq.children[step.child])
            if (step.slot < 0 || step.slot >= slots.size) return false
            seq = slots[step.slot]
        }
        return true
    }

    /** 按路径找到对应的槽。路径失效时返回根槽。 */
    fun slotAt(path: SlotPath): Seq {
        var seq = root
        for (step in path.steps) {
            if (step.child < 0 || step.child >= seq.children.size) return root
            val node = seq.children[step.child]
            val slots = slotsOf(node)
            if (step.slot < 0 || step.slot >= slots.size) return seq
            seq = slots[step.slot]
        }
        return seq
    }

    val current: Seq get() = slotAt(cursor)

    // ------------------------------------------------------------------ 插入

    /** 在当前光标处插入一个节点；[enterSlot] 不为空则顺便把光标移进它的某个槽。 */
    fun insert(node: Node, enterSlot: Int? = null) {
        // 批次 83：有选区时键入即替换选区（见 nextArgument 选中预置参数的说明）。
        deleteSelection()
        val seq = current
        val at = cursor.offset.coerceIn(0, seq.children.size)
        seq.children.add(at, node)
        cursor = if (enterSlot == null) {
            SlotPath(cursor.steps, at + 1)
        } else {
            cursor.push(at, enterSlot)
        }
    }

    /**
     * 插入一个字符。数字和小数点会**并进左边那个数字字面量**，
     * 而不是各建一个节点 —— 否则 `42` 是两个节点，退格只删最后一位。
     */
    fun insertChar(ch: String) {
        // 批次 83：有选区时键入即替换选区（如选中预置根指数 2 后直接打 3）。
        deleteSelection()
        val seq = current
        if (cursor.offset > 0 && cursor.offset <= seq.children.size) {
            val left = seq.children[cursor.offset - 1]
            if (left is Lit && NUMBER_TEXT.matches(left.text) && NUMBER_CHAR.matches(ch)) {
                seq.children[cursor.offset - 1] = Lit(left.text + ch)
                return
            }
            if (left is Lit && SCIENTIFIC_TEXT.matches(left.text) &&
                SCIENTIFIC_TAIL_CHAR.matches(ch)
            ) {
                seq.children[cursor.offset - 1] = Lit(left.text + ch)
                return
            }
        }
        insert(Lit(ch))
    }

    /**
     * E 键：科学计数法。数字字面量后面追加 `E`（之后输入的数字/正负号继续并入同一个
     * 字面量，序列化为 `2E3`）；不在数字后则插入独立的 `E` 记号。
     */
    fun insertScientificMarker() {
        deleteSelection()
        val seq = current
        if (cursor.offset > 0 && cursor.offset <= seq.children.size) {
            val left = seq.children[cursor.offset - 1]
            if (left is Lit && NUMBER_TEXT.matches(left.text) && !left.text.contains('E')) {
                seq.children[cursor.offset - 1] = Lit(left.text + "E")
                return
            }
            if (left is Lit && SCIENTIFIC_TEXT.matches(left.text)) return
        }
        insert(Lit("E"))
    }

    /** 造一个大运算符。光标落在 body 槽（要填的那个）。 */
    fun makeBigOp(
        kind: String,
        variable: String = "x",
        lower: String = "",
        upper: String = "",
    ) {
        fun lit(t: String): Seq =
            if (t.isEmpty()) Seq() else Seq(mutableListOf<Node>(Lit(t)))
        insert(
            BigOp(
                kind = kind,
                body = Seq(),
                variable = lit(variable),
                lower = lit(lower),
                upper = lit(upper),
            ),
            enterSlot = 0,
        )
    }

    fun makeBrace() {
        insert(Brace(Seq()), enterSlot = 0)
    }

    /**
     * 插入 2×2 矩阵模板 `[[1,2],[3,4]]`（批次 11b 矩阵键；Giac 矩阵语法）。
     * 光标停在第 1 行第 1 列元素槽，用户可直接开始改第一个元素。
     */
    fun makeMatrix2x2() {
        fun row(a: String, b: String): Brace =
            Brace(
                Seq(
                    mutableListOf<Node>(
                        Lit(a), Lit(","), Lit(b),
                    ),
                ),
            )
        val matrix = Brace(
            Seq(
                mutableListOf<Node>(
                    row("1", "2"),
                    Lit(","),
                    row("3", "4"),
                ),
            ),
        )
        val parentSteps = cursor.steps
        val at = cursor.offset.coerceIn(0, current.children.size)
        insert(matrix)
        // 根/当前槽 → 外层花括号槽 0 → 第一行花括号槽 0（第一个元素）。
        cursor = SlotPath(parentSteps + listOf(SlotStep(at, 0), SlotStep(0, 0)), 0)
        selection = null
    }

    fun makeGroup() {
        insert(Group(Seq()), enterSlot = 0)
    }

    /**
     * 把当前槽里光标左边那个节点取出来（没有则返回 null），并把它从槽里摘掉。
     * `^`、`/` 这类「把前面那个东西变成结构的一部分」的操作靠它实现。
     */
    fun takeLeft(): Node? {
        val seq = current
        if (cursor.offset <= 0 || cursor.offset > seq.children.size) return null
        cursor = SlotPath(cursor.steps, cursor.offset - 1)
        return seq.children.removeAt(cursor.offset)
    }

    /** 制造一个幂：底 = 光标左边那个节点（没有就用空底），光标落到指数上。 */
    fun makePower() {
        val base = takeLeft()
        val node = Pow(
            base = if (base == null) Seq() else Seq(mutableListOf(base)),
            exp = Seq(),
        )
        insert(node, enterSlot = 1)
    }

    /** 制造一个分式：分子 = 光标左边那个节点（没有就空着），光标落到分母上。 */
    fun makeFraction() {
        val num = takeLeft()
        val node = Frac(
            num = if (num == null) Seq() else Seq(mutableListOf(num)),
            den = Seq(),
        )
        insert(node, enterSlot = 1)
    }

    /**
     * 制造一个函数调用，光标落在第一个参数槽。
     * [prefill] 每一项对应一个参数：空串表示留一个空槽，非空则预置成字面量。
     */
    fun makeFunction(name: String, prefill: List<String> = emptyList()) {
        val args = mutableListOf<Seq>()
        for (p in prefill) {
            args.add(if (p.isEmpty()) Seq() else Seq(mutableListOf<Node>(Lit(p))))
        }
        if (prefill.isEmpty()) args.add(Seq())
        insert(Func(name, args), enterSlot = 0)
    }

    /** 切到当前函数调用的下一个参数；已经是最后一个就新建一个参数槽。返回是否处理了。 */
    fun nextArgument(): Boolean {
        if (cursor.steps.isEmpty()) return false
        val here = cursor.steps.last()
        val parent = SlotPath(cursor.steps.subList(0, cursor.steps.size - 1), 0)
        val siblings = slotAt(parent)
        if (here.child >= siblings.children.size) return false

        val node = siblings.children[here.child]
        if (node !is Func) return false

        var target = here.slot + 1
        if (target >= node.args.size) {
            node.args.add(Seq())
            target = node.args.size - 1
        }
        val targetPath = parent.push(here.child, target)
        cursor = targetPath
        // 批次 83：目标槽已有内容（如长按 √ 预置的根指数 2、solve/diff 的 x）时整段选中，
        // 直接键入即替换；否则旧行为是把新数字拼在 2 前面/后面（32 / 23），根指数改不了。
        val existing = node.args[target].children.size
        selection = if (existing > 0) SlotRange(targetPath, 0, existing) else null
        return true
    }

    // ------------------------------------------------------------------ 光标移动

    /** 整棵树里所有合法的光标位置，按深度优先枚举（顺序约等于阅读顺序）。 */
    fun cursorPositions(): List<SlotPath> {
        val out = mutableListOf<SlotPath>()
        fun walk(seq: Seq, steps: List<SlotStep>) {
            for (i in 0..seq.children.size) {
                out.add(SlotPath(steps, i))
                if (i == seq.children.size) break
                val slots = slotsOf(seq.children[i])
                for (s in slots.indices) {
                    walk(slots[s], steps + SlotStep(i, s))
                }
            }
        }
        walk(root, emptyList())
        return out
    }

    /** ←/→ 键：光标移到上一个 / 下一个位置，并取消选区。端点处原地不动。 */
    fun moveCursor(dir: Int) {
        val all = cursorPositions()
        val i = all.indexOf(cursor)
        if (i < 0) return
        cursor = all[(i + dir).coerceIn(0, all.size - 1)]
        selection = null
    }

    // ------------------------------------------------------------------ 删除

    /** 退格。规则见 Dart 版注释：逐位删数字、钻进未填完的模板、已填完的整块删。 */
    fun backspace() {
        val sel = selection
        if (sel != null && !sel.isEmpty) {
            deleteSelection()
            return
        }

        val seq = current

        if (cursor.offset > 0 && cursor.offset <= seq.children.size) {
            val node = seq.children[cursor.offset - 1]

            // 规则 1：数字字面量逐位删（含科学计数法 2E3）
            if (node is Lit &&
                (NUMBER_TEXT.matches(node.text) || SCIENTIFIC_TEXT.matches(node.text)) &&
                node.text.length > 1
            ) {
                seq.children[cursor.offset - 1] = Lit(node.text.substring(0, node.text.length - 1))
                return
            }

            val slots = slotsOf(node)
            if (slots.isEmpty()) {
                seq.children.removeAt(cursor.offset - 1)
                cursor = SlotPath(cursor.steps, cursor.offset - 1)
                return
            }
            if (slots.any { it.children.isEmpty() }) {
                // 规则 2：钻进最后一个空槽
                val i = slots.indexOfLast { it.children.isEmpty() }
                cursor = cursor.push(cursor.offset - 1, i)
                return
            }
            // 规则 3：整个删掉
            seq.children.removeAt(cursor.offset - 1)
            cursor = SlotPath(cursor.steps, cursor.offset - 1)
            return
        }

        // 已经在槽的最左边：退回父槽
        val up = cursor.parent ?: return
        val parentSeq = slotAt(SlotPath(up.steps, up.offset))
        val idx = up.offset - 1
        if (idx >= 0 && idx < parentSeq.children.size) {
            val child = parentSeq.children[idx]
            if (slotsOf(child).any { it.children.isEmpty() }) {
                parentSeq.children.removeAt(idx)
                cursor = SlotPath(up.steps, idx)
                return
            }
        }
        cursor = up
    }

    /** 用另一个槽的内容整体替换（粘贴用）。光标落到末尾。 */
    fun replaceWith(other: Seq) {
        root.children.clear()
        root.children.addAll(other.children)
        cursor = SlotPath(emptyList(), root.children.size)
        selection = null
    }

    fun clear() {
        root.children.clear()
        cursor = SlotPath.ROOT
        selection = null
    }

    // ------------------------------------------------------------------ 序列化

    fun toGiac(): String = GiacSerializer.serializeSeq(root)

    /** 兼容旧调用名（批次 60 起输出 Giac 语法）。 */
    fun toSymja(): String = toGiac()

    /** 找出「上下限只填了一边」的大运算符，没有就返回 null。 */
    val incompleteBoundsError: String?
        get() {
            fun walk(seq: Seq): String? {
                for (node in seq.children) {
                    // 批次 93：limit 没有上下限之分，清空极限值槽时原来会把字面量 Null 送进 Giac。
                    if (node is BigOp && bigOpKind(node.kind) == "limit" && node.lower.children.isEmpty()) {
                        return "limit 的极限值还没填"
                    }
                    if (node is BigOp && node.needsUpper &&
                        node.lower.children.isEmpty() != node.upper.children.isEmpty()
                    ) {
                        val missing = if (node.lower.children.isEmpty()) "下限" else "上限"
                        return "${node.kind} 的${missing}还没填"
                    }
                    // 批次 83：ⁿ√ 模板（surd）两个槽没填时给可读提示，不把 surd(x, Null) 送进 Giac。
                    if (node is Func && node.name == "surd") {
                        if (node.args.isEmpty() || node.args[0].children.isEmpty()) {
                            return "ⁿ√ 的被开方数还没填"
                        }
                        if (node.args.size < 2 || node.args[1].children.isEmpty()) {
                            return "ⁿ√ 的根指数还没填"
                        }
                    }
                    for (slot in slotsOf(node)) {
                        val e = walk(slot)
                        if (e != null) return e
                    }
                }
                return null
            }
            return walk(root)
        }

    companion object {
        private val NUMBER_TEXT = Regex("^[0-9.]+$")
        private val NUMBER_CHAR = Regex("^[0-9.]$")
        private val SCIENTIFIC_TEXT = Regex("^[0-9.]+E[+-]?[0-9]*$")
        private val SCIENTIFIC_TAIL_CHAR = Regex("^[0-9]$|^[+-]$")

        /** 节点的槽列表（顺序即槽编号）。 */
        fun slotsOf(node: Node): List<Seq> = when (node) {
            is Func -> node.args
            is Frac -> listOf(node.num, node.den) // 0=分子 1=分母
            is Pow -> listOf(node.base, node.exp) // 0=底 1=指数
            is Group -> listOf(node.inner)
            is Brace -> listOf(node.inner)
            is BigOp -> if (node.needsUpper) {
                listOf(node.body, node.variable, node.lower, node.upper)
            } else {
                listOf(node.body, node.variable, node.lower)
            }
            is Postfix -> listOf(node.operand)
            is Lit -> emptyList()
        }
    }
}
