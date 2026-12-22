package com.nonvioce.cal.engine

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * 批次 54：Mathematica 风格列表/作用域/迭代结构的 SymEngine 适配层。
 *
 * 前端与工具页仍拼 Mathematica 风格串，但 SymEngine 只有标量代数。这里对
 * `With` / `Module` / `Table` / `Total` / `Mean` / `Round` / `Rationalize`
 * （列表逐项）/ `StirlingS2` / `Cross` / `While` 等做纯 Kotlin 求值或翻译，
 * 标量代数部分最终交回 [SymEngineCore.evalTranslated] -> SymEngine JNI。
 * 所有结果统一是可直接展示的文本（列表用 `{a, b}`，布尔用 `True/False`）。
 */
internal object SymEngineRawEval {

    private val IDENT = Regex("[A-Za-z_$][A-Za-z0-9_$]*")
    private val DECIMAL_LITERAL =
        Regex("^[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?$")
    private val INTEGER_LITERAL = Regex("^[+-]?\\d+$")
    private val FRACTION_LITERAL = Regex("^\\s*([+-]?\\d+)\\s*/\\s*([+-]?\\d+)\\s*$")

    private val SPECIAL_FUNCTIONS = setOf(
        "With", "Module", "Table", "Total", "Mean", "Total", "Length",
        "Round", "Rationalize", "N", "StirlingS2", "Cross", "Factorial",
        "Binomial", "Max", "Min", "Sort", "Flatten", "Accumulate", "First",
        "Last", "Equal", "Less", "Greater", "GreaterEqual", "LessEqual",
        "And", "Or", "Not", "If", "Which", "While", "Break", "AppendTo",
        // 批次 57：复数、逻辑、列表、数论、统计、级数/方程、矩阵、正交多项式
        "Re", "Im", "Conjugate", "Arg", "ComplexExpand", "Chop", "RealDigits",
        "Precision", "Accuracy", "Xor", "Implies", "Equivalent", "Unequal",
        "Range", "Rest", "Most", "Take", "Drop", "Join", "Append", "Prepend",
        "Insert", "Delete", "Select", "Map", "Apply", "Reverse", "Partition",
        "Riffle", "Split", "Union", "Intersection", "Complement", "Subsets",
        "MemberQ", "Permutations", "GCD", "LCM", "Mod", "Prime", "PrimeQ",
        "NextPrime", "PrimePi", "FactorInteger", "Divisors", "EulerPhi",
        "MoebiusMu", "DivisorSigma", "JacobiSymbol", "Multinomial", "Fibonacci",
        "LucasL", "BernoulliB", "StirlingS1", "CatalanNumber", "PartitionsP",
        "HarmonicNumber", "Median", "Variance", "StandardDeviation", "Covariance",
        "Correlation", "Quantile", "Quartiles", "Sum", "Product", "Series",
        "NSolve", "Roots", "FindRoot", "Det", "Inverse", "Transpose",
        "Eigenvalues", "Eigenvectors", "MatrixPower", "MatrixRank", "Tr",
        "Norm", "IdentityMatrix", "DiagonalMatrix", "RowReduce", "Dot",
        "LinearSolve", "Numerator", "Denominator", "HermiteH", "LaguerreL",
        "LegendreP", "ChebyshevT", "ChebyshevU",
    )

    private class BreakSignal : Exception()

    fun eval(rawInput: String, env: Map<String, String> = emptyMap()): String {
        var raw = rawInput.trim()
        if (raw.isEmpty()) throw SymEngineException("表达式为空")
        // 顶层分号序列：Module/While 的函数体里会出现赋值 + 结果。
        val statements = splitTopLevel(raw, ';')
        if (statements.size > 1) {
            val mutableEnv = env.toMutableMap()
            return evalSequence(statements, mutableEnv)
        }
        raw = stripOuterParens(raw)
        if (raw.isEmpty()) throw SymEngineException("表达式为空")
        if (env.isNotEmpty()) {
            // 特殊形式/列表字面量由各自处理器按参数递归代入环境；
            // 不能把局部变量直接代入 While/Module 的原始代码，否则赋值目标会被替换成值。
            val call = parseCall(raw)
            val isSpecialCall = call != null && call.first in SPECIAL_FUNCTIONS
            val isList = raw.startsWith("{") && matchingClose(raw, 0, '{', '}') == raw.length - 1
            if (!isSpecialCall && !isList) raw = substitute(raw, env)
        }
        raw = stripOuterParens(raw.trim())
        if (raw.isEmpty()) throw SymEngineException("表达式为空")
        return evalExpr(raw, env)
    }

    private fun evalSequence(statements: List<String>, env: MutableMap<String, String>): String {
        var last = "Null"
        for (part in statements) {
            val stmt = part.trim()
            if (stmt.isEmpty()) continue
            val assigned = tryAssignment(stmt, env)
            if (assigned != null) {
                last = assigned
                continue
            }
            if (stmt == "Break[]" || stmt == "Break") throw BreakSignal()
            last = eval(stmt, env)
        }
        return last
    }

    /** 处理 `x = expr` / `x += expr` / `x++` 等赋值，返回新值或 null（不是赋值语句）。 */
    private fun tryAssignment(stmt: String, env: MutableMap<String, String>): String? {
        val inc = Regex("^([A-Za-z_$][A-Za-z0-9_$]*)\\s*(\\+\\+|--)$").matchEntire(stmt)
        if (inc != null) {
            val name = inc.groupValues[1]
            val cur = env[name] ?: name
            val delta = if (inc.groupValues[2] == "++") "1" else "-1"
            val value = symEval("($cur)+($delta)")
            env[name] = value
            return value
        }
        val opMatch = findTopLevelAssignment(stmt)
        if (opMatch == null) return null
        val (lhsRaw, op, rhsRaw) = opMatch
        val name = lhsRaw.trim()
        if (!IDENT.matches(name)) return null
        val rhs = eval(rhsRaw, env)
        val old = env[name] ?: name
        val value = when (op) {
            "=" -> rhs
            "+=" -> symEval("($old)+($rhs)")
            "-=" -> symEval("($old)-($rhs)")
            "*=" -> symEval("($old)*($rhs)")
            "/=" -> symEval("($old)/($rhs)")
            else -> return null
        }
        env[name] = value
        return value
    }

    private fun evalExpr(rawInput: String, env: Map<String, String>): String {
        var raw = stripOuterParens(rawInput.trim())
        if (raw == "True" || raw == "False") return raw

        // 顶层逻辑 / 比较运算（函数形式 Equal/Less/... 在 handle 里也有）。
        splitTopLevelToken(raw, "||")?.let { (l, r) ->
            if (eval(l, env) == "True") return "True"
            return eval(r, env)
        }
        splitTopLevelToken(raw, "&&")?.let { (l, r) ->
            if (eval(l, env) != "True") return "False"
            return eval(r, env)
        }
        splitTopLevelToken(raw, "==")?.let { (l, r) ->
            return if (sameValue(eval(l, env), eval(r, env))) "True" else "False"
        }
        splitTopLevelToken(raw, "!=")?.let { (l, r) ->
            return if (sameValue(eval(l, env), eval(r, env))) "False" else "True"
        }
        splitTopLevelToken(raw, "<=")?.let { (l, r) ->
            return if (compareValues(eval(l, env), eval(r, env)) <= 0) "True" else "False"
        }
        splitTopLevelToken(raw, ">=")?.let { (l, r) ->
            return if (compareValues(eval(l, env), eval(r, env)) >= 0) "True" else "False"
        }
        splitTopLevelToken(raw, "<")?.let { (l, r) ->
            return if (compareValues(eval(l, env), eval(r, env)) < 0) "True" else "False"
        }
        splitTopLevelToken(raw, ">")?.let { (l, r) ->
            return if (compareValues(eval(l, env), eval(r, env)) > 0) "True" else "False"
        }

        if (raw.startsWith("{") && matchingClose(raw, 0, '{', '}') == raw.length - 1) {
            return evalList(raw, env)
        }

        val call = parseCall(raw)
        if (call != null && call.first in SPECIAL_FUNCTIONS) {
            return handle(call.first, call.second, env)
        }

        // 会话赋值/函数定义之外的普通标量表达式交回 SymEngine 翻译层。
        return SymEngineCore.evalTranslated(raw)
    }

    private fun handle(name: String, args: List<String>, env: Map<String, String>): String =
        when (name) {
            "With" -> {
                if (args.size < 2) throw SymEngineException("With 需要绑定列表和表达式")
                val bindings = parseBindings(args[0], allowBare = false)
                val innerEnv = env.toMutableMap()
                for ((n, expr) in bindings) {
                    innerEnv[n] = eval(expr ?: throw SymEngineException("With 绑定的 $n 缺少值"), env)
                }
                eval(args[1], innerEnv)
            }

            "Module" -> {
                if (args.size < 2) throw SymEngineException("Module 需要局部变量表和表达式")
                val locals = parseBindings(args[0], allowBare = true)
                val innerEnv = env.toMutableMap()
                for ((n, expr) in locals) {
                    innerEnv[n] = if (expr != null) {
                        eval(expr, env)
                    } else {
                        freshSymbol(n)
                    }
                }
                val statements = splitTopLevel(args[1], ';')
                evalSequence(statements, innerEnv)
            }

            "Table" -> {
                if (args.size < 2) throw SymEngineException("Table 需要表达式和迭代器")
                evalTable(args[0], args.drop(1), env)
            }

            "Total" -> {
                if (args.isEmpty()) throw SymEngineException("Total 缺少列表")
                val value = eval(args[0], env)
                if (!isListString(value)) value else sumList(value)
            }

            "Mean" -> {
                if (args.isEmpty()) throw SymEngineException("Mean 缺少列表")
                val value = eval(args[0], env)
                if (!isListString(value)) value
                else {
                    val items = splitTopLevelList(value)
                    if (items.isEmpty()) throw SymEngineException("Mean 的列表为空")
                    symEval("(${sumItems(items)})/(${items.size})")
                }
            }

            "Length" -> {
                if (args.isEmpty()) throw SymEngineException("Length 缺少列表")
                val value = eval(args[0], env)
                if (isListString(value)) splitTopLevelList(value).size.toString() else "1"
            }

            "Round" -> {
                if (args.isEmpty()) throw SymEngineException("Round 缺少参数")
                val value = eval(args[0], env)
                val step = args.getOrNull(1)?.let { eval(it, env) }
                mapScalar(value) { roundScalar(it, step) }
            }

            "Rationalize" -> {
                if (args.isEmpty()) throw SymEngineException("Rationalize 缺少参数")
                val value = eval(args[0], env)
                mapScalar(value) { item ->
                    rationalizeDecimal(item.trim())
                }
            }

            "N" -> {
                if (args.isEmpty()) throw SymEngineException("N 缺少参数")
                val digits = args.getOrNull(1)?.let {
                    eval(it, env).trim().toIntOrNull()
                } ?: 15
                val value = eval(args[0], env)
                evalN(value, digits)
            }

            "StirlingS2" -> {
                if (args.size < 2) throw SymEngineException("StirlingS2 需要两个整数参数")
                val n = toBigInteger(eval(args[0], env))
                    ?: throw SymEngineException("StirlingS2 的第一个参数必须是非负整数")
                val k = toBigInteger(eval(args[1], env))
                    ?: throw SymEngineException("StirlingS2 的第二个参数必须是非负整数")
                stirling2(n, k).toString()
            }

            "Factorial" -> {
                if (args.isEmpty()) throw SymEngineException("Factorial 缺少参数")
                val value = eval(args[0], env)
                val n = toBigInteger(value)
                if (n != null && n >= BigInteger.ZERO && n <= BigInteger.valueOf(10000)) {
                    factorial(n).toString()
                } else {
                    symEval("gamma(($value)+1)")
                }
            }

            "Binomial" -> {
                if (args.size < 2) throw SymEngineException("Binomial 需要两个参数")
                val nValue = eval(args[0], env)
                val kValue = eval(args[1], env)
                val n = toBigInteger(nValue)
                val k = toBigInteger(kValue)
                if (n != null && k != null && n >= BigInteger.ZERO) {
                    binomial(n, k).toString()
                } else {
                    symEval("gamma(($nValue)+1)/(gamma(($kValue)+1)*gamma(($nValue)-($kValue)+1))")
                }
            }

            "Cross" -> {
                if (args.size < 2) throw SymEngineException("Cross 需要两个向量")
                val a = splitTopLevelList(eval(args[0], env))
                val b = splitTopLevelList(eval(args[1], env))
                if (a.size < 3 || b.size < 3) throw SymEngineException("Cross 只支持三维向量")
                val c1 = symEval("(${a[1]})*(${b[2]})-(${a[2]})*(${b[1]})")
                val c2 = symEval("(${a[2]})*(${b[0]})-(${a[0]})*(${b[2]})")
                val c3 = symEval("(${a[0]})*(${b[1]})-(${a[1]})*(${b[0]})")
                "{$c1, $c2, $c3}"
            }

            "Max", "Min" -> {
                if (args.isEmpty()) throw SymEngineException("$name 缺少参数")
                val values = args.flatMap { arg ->
                    val v = eval(arg, env)
                    if (isListString(v)) splitTopLevelList(v) else listOf(v)
                }
                if (values.isEmpty()) throw SymEngineException("$name 的参数为空")
                var best = values[0]
                for (v in values.drop(1)) {
                    val cmp = compareValues(v, best)
                    if ((name == "Max" && cmp > 0) || (name == "Min" && cmp < 0)) best = v
                }
                best
            }

            "Sort" -> {
                if (args.isEmpty()) throw SymEngineException("Sort 缺少列表")
                val items = splitTopLevelList(eval(args[0], env))
                val sorted = items.sortedWith(object : Comparator<String> {
                    override fun compare(a: String, b: String): Int {
                        val da = numericDouble(a)
                        val db = numericDouble(b)
                        return if (da != null && db != null) da.compareTo(db)
                        else compareValues(a, b)
                    }
                })
                "{" + sorted.joinToString(", ") + "}"
            }

            "Flatten" -> {
                if (args.isEmpty()) throw SymEngineException("Flatten 缺少列表")
                val depth = args.getOrNull(1)?.let { eval(it, env).trim().toIntOrNull() } ?: 1
                val value = eval(args[0], env)
                if (!isListString(value)) value else "{" + flattenItems(value, depth).joinToString(", ") + "}"
            }

            "Accumulate" -> {
                if (args.isEmpty()) throw SymEngineException("Accumulate 缺少列表")
                val items = splitTopLevelList(eval(args[0], env))
                val out = mutableListOf<String>()
                var running = "0"
                for (item in items) {
                    running = symEval("($running)+($item)")
                    out.add(running)
                }
                "{" + out.joinToString(", ") + "}"
            }

            "First" -> {
                val items = splitTopLevelList(eval(args[0], env))
                items.firstOrNull() ?: throw SymEngineException("First 的列表为空")
            }

            "Last" -> {
                val items = splitTopLevelList(eval(args[0], env))
                items.lastOrNull() ?: throw SymEngineException("Last 的列表为空")
            }

            "Equal", "Less", "Greater", "GreaterEqual", "LessEqual" -> {
                if (args.size < 2) throw SymEngineException("$name 至少需要两个参数")
                val values = args.map { eval(it, env) }
                for (i in 0 until values.size - 1) {
                    val cmp = compareValues(values[i], values[i + 1])
                    val ok = when (name) {
                        "Equal" -> cmp == 0
                        "Less" -> cmp < 0
                        "Greater" -> cmp > 0
                        "GreaterEqual" -> cmp >= 0
                        else -> cmp <= 0
                    }
                    if (!ok) return "False"
                }
                "True"
            }

            "And" -> {
                for (arg in args) {
                    if (eval(arg, env) != "True") return "False"
                }
                "True"
            }

            "Or" -> {
                for (arg in args) {
                    if (eval(arg, env) == "True") return "True"
                }
                "False"
            }

            "Not" -> if (args.isNotEmpty() && eval(args[0], env) == "True") "False" else "True"

            "If" -> {
                if (args.size < 2) throw SymEngineException("If 需要条件和结果")
                if (eval(args[0], env) == "True") {
                    eval(args[1], env)
                } else {
                    args.getOrNull(2)?.let { eval(it, env) } ?: "Null"
                }
            }

            "Which" -> {
                var i = 0
                while (i + 1 < args.size) {
                    if (eval(args[i], env) == "True") return eval(args[i + 1], env)
                    i += 2
                }
                "Null"
            }

            "While" -> {
                if (args.size < 2) throw SymEngineException("While 需要条件和循环体")
                @Suppress("UNCHECKED_CAST")
                val innerEnv: MutableMap<String, String> =
                    (env as? MutableMap<String, String>) ?: env.toMutableMap()
                var guard = 0
                try {
                    while (eval(args[0], innerEnv) == "True") {
                        if (++guard > 100000) throw SymEngineException("While 循环次数超过上限")
                        val bodyStatements = splitTopLevel(args[1], ';')
                        evalSequence(bodyStatements, innerEnv)
                    }
                } catch (_: BreakSignal) {
                    // Break[] 退出循环
                }
                "Null"
            }

            "Break" -> throw BreakSignal()

            "AppendTo" -> {
                if (args.size < 2) throw SymEngineException("AppendTo 需要变量和值")
                val varName = args[0].trim()
                if (!IDENT.matches(varName)) throw SymEngineException("AppendTo 第一个参数必须是变量名")
                val current = env[varName] ?: "{}"
                val extra = eval(args[1], env)
                val items = if (isListString(current)) splitTopLevelList(current) else listOf(current)
                val next = "{" + (items + extra).joinToString(", ") + "}"
                if (env is MutableMap<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    (env as MutableMap<String, String>)[varName] = next
                }
                next
            }

            else -> handleMath(name, args, env)
        }

    // ------------------------------------------------------------------ 批次 57 扩展

    private fun handleMath(name: String, args: List<String>, env: Map<String, String>): String =
        when (name) {
            "Re", "Im", "Conjugate", "Arg", "ComplexExpand" -> handleComplex(name, args, env)
            "Chop" -> {
                val v = eval(args[0], env)
                mapScalar(v) { item ->
                    val d = numericDouble(item)
                    if (d != null && kotlin.math.abs(d) <= 1e-10) "0" else item
                }
            }
            "RealDigits" -> {
                val v = eval(args[0], env).trim()
                val d = numericDouble(v) ?: throw SymEngineException("RealDigits 需要实数：$v")
                if (kotlin.math.abs(d - kotlin.math.round(d)) <= 1e-12) {
                    val digits = kotlin.math.abs(kotlin.math.round(d)).toLong().toString()
                        .filter { it.isDigit() }.toCharArray()
                    if (digits.isEmpty()) "{{0}, 1}"
                    else "{{" + digits.map { it.toString() }.joinToString(", ") + "}, " + digits.size + "}"
                } else {
                    val bd = BigDecimal.valueOf(kotlin.math.abs(d)).stripTrailingZeros()
                    val text = bd.toPlainString().replace(".", "").trimStart('0')
                    val digits = text.trimEnd('0').ifEmpty { "0" }
                    "{{" + digits.toCharArray().map { it.toString() }.joinToString(", ") + "}, ${1 - bd.scale()}}"
                }
            }
            "Precision", "Accuracy" -> {
                val v = eval(args[0], env).trim()
                if (DECIMAL_LITERAL.matches(v) && (v.contains('.') || v.contains('e') || v.contains('E'))) {
                    "MachinePrecision"
                } else {
                    "Infinity"
                }
            }
            "Xor" -> {
                var parity = 0
                for (a in args) if (eval(a, env) == "True") parity++
                if (parity % 2 == 1) "True" else "False"
            }
            "Implies" -> {
                if (args.size < 2) throw SymEngineException("Implies 需要两个参数")
                val a = eval(args[0], env) == "True"
                val b = eval(args[1], env) == "True"
                if (!a || b) "True" else "False"
            }
            "Equivalent" -> {
                if (args.isEmpty()) "True" else {
                    val first = eval(args[0], env) == "True"
                    if (args.drop(1).all { (eval(it, env) == "True") == first }) "True" else "False"
                }
            }
            "Unequal" -> {
                if (args.size < 2) throw SymEngineException("Unequal 至少需要两个参数")
                val values = args.map { eval(it, env) }
                for (i in values.indices) for (j in i + 1 until values.size) {
                    if (sameValue(values[i], values[j])) return "False"
                }
                "True"
            }
            "Range" -> handleRange(args, env)
            "Rest" -> {
                val items = splitTopLevelList(eval(args[0], env))
                formatList(if (items.size <= 1) emptyList() else items.drop(1))
            }
            "Most" -> {
                val items = splitTopLevelList(eval(args[0], env))
                formatList(if (items.size <= 1) emptyList() else items.dropLast(1))
            }
            "Take" -> handleTakeDrop("Take", args, env)
            "Drop" -> handleTakeDrop("Drop", args, env)
            "Join" -> {
                val all = args.flatMap { splitTopLevelList(eval(it, env)) }
                formatList(all)
            }
            "Append" -> {
                val items = splitTopLevelList(eval(args[0], env)).toMutableList()
                items.add(eval(args[1], env))
                formatList(items)
            }
            "Prepend" -> {
                val items = splitTopLevelList(eval(args[0], env)).toMutableList()
                items.add(0, eval(args[1], env))
                formatList(items)
            }
            "Insert" -> {
                val items = splitTopLevelList(eval(args[0], env)).toMutableList()
                val item = eval(args[1], env)
                val pos = toBigInteger(eval(args[2], env))?.toInt()
                    ?: throw SymEngineException("Insert 的位置必须是整数")
                val idx = (if (pos > 0) pos - 1 else items.size + pos).coerceIn(0, items.size)
                items.add(idx, item)
                formatList(items)
            }
            "Delete" -> {
                val items = splitTopLevelList(eval(args[0], env)).toMutableList()
                val pos = toBigInteger(eval(args[1], env))?.toInt()
                    ?: throw SymEngineException("Delete 的位置必须是整数")
                val idx = (if (pos > 0) pos - 1 else items.size + pos)
                if (idx in items.indices) items.removeAt(idx)
                formatList(items)
            }
            "Select" -> {
                if (args.size < 2) throw SymEngineException("Select 需要列表和谓词")
                val items = splitTopLevelList(eval(args[0], env))
                val pred = args[1].trim()
                formatList(items.filter { evalPredicate(pred, it, env) })
            }
            "Map" -> {
                if (args.size < 2) throw SymEngineException("Map 需要函数和列表")
                val fn = args[0].trim()
                val items = splitTopLevelList(eval(args[1], env))
                formatList(items.map { applyUnary(fn, it, env) })
            }
            "Apply" -> {
                if (args.isEmpty()) throw SymEngineException("Apply 缺少参数")
                if (args.size == 1) return eval(args[0], env)
                val fn = args[0].trim()
                val items = splitTopLevelList(eval(args[1], env))
                when (fn) {
                    "Plus" -> symEval("(" + sumItems(items) + ")")
                    "Times" -> symEval(items.joinToString("*") { "($it)" })
                    "List" -> formatList(items)
                    else -> eval("$fn[" + items.joinToString(", ") + "]", env)
                }
            }
            "Reverse" -> formatList(splitTopLevelList(eval(args[0], env)).reversed())
            "Partition" -> {
                val items = splitTopLevelList(eval(args[0], env))
                val n = toBigInteger(eval(args[1], env))?.toInt()
                    ?: throw SymEngineException("Partition 的长度必须是正整数")
                if (n <= 0) throw SymEngineException("Partition 的长度必须大于 0")
                val groups = items.chunked(n).filter { it.size == n }.map { formatList(it) }
                formatList(groups)
            }
            "Riffle" -> {
                val items = splitTopLevelList(eval(args[0], env))
                val sep = eval(args[1], env)
                val out = ArrayList<String>()
                for ((i, item) in items.withIndex()) {
                    if (i > 0) out.add(sep)
                    out.add(item)
                }
                formatList(out)
            }
            "Split" -> {
                val items = splitTopLevelList(eval(args[0], env))
                val groups = ArrayList<List<String>>()
                var cur = ArrayList<String>()
                for (item in items) {
                    if (cur.isNotEmpty() && !sameValue(cur.last(), item)) {
                        groups.add(cur)
                        cur = ArrayList<String>()
                    }
                    cur.add(item)
                }
                if (cur.isNotEmpty()) groups.add(cur)
                formatList(groups.map { formatList(it) })
            }
            "Union" -> {
                val all = args.flatMap { splitTopLevelList(eval(it, env)) }
                formatList(sortItems(distinctItems(all)))
            }
            "Intersection" -> {
                if (args.isEmpty()) return "{}"
                val lists = args.map { splitTopLevelList(eval(it, env)) }
                val common = distinctItems(lists[0]).filter { item ->
                    lists.drop(1).all { l -> l.any { sameValue(it, item) } }
                }
                formatList(sortItems(common))
            }
            "Complement" -> {
                if (args.size < 2) throw SymEngineException("Complement 需要至少两个列表")
                val base = distinctItems(splitTopLevelList(eval(args[0], env)))
                val others = args.drop(1).flatMap { splitTopLevelList(eval(it, env)) }
                formatList(base.filter { item -> others.none { sameValue(it, item) } })
            }
            "Subsets" -> {
                val items = splitTopLevelList(eval(args[0], env))
                if (items.size > 16) throw SymEngineException("Subsets 元素过多")
                val out = ArrayList<List<String>>()
                for (mask in 0 until (1 shl items.size)) {
                    val subset = items.filterIndexed { i, _ -> (mask and (1 shl i)) != 0 }
                    out.add(subset)
                }
                out.sortBy { it.size }
                formatList(out.map { formatList(it) })
            }
            "MemberQ" -> {
                val items = splitTopLevelList(eval(args[0], env))
                val target = eval(args[1], env)
                if (items.any { sameValue(it, target) }) "True" else "False"
            }
            "Permutations" -> {
                val items = splitTopLevelList(eval(args[0], env))
                if (items.size > 8) throw SymEngineException("Permutations 元素过多")
                val out = ArrayList<List<String>>()
                fun permute(prefix: MutableList<String>, rest: List<String>) {
                    if (rest.isEmpty()) { out.add(prefix.toList()); return }
                    for (i in rest.indices) {
                        val next = prefix.toMutableList()
                        next.add(rest[i])
                        permute(next, rest.filterIndexed { j, _ -> j != i })
                    }
                }
                permute(ArrayList<String>(), items)
                val unique = out.map { formatList(it) }.distinct()
                formatList(unique)
            }
            "GCD", "LCM" -> handleGcdLcm(name, args, env)
            "Mod" -> {
                val m = bigArg(args, 0, env, "Mod")
                val n = bigArg(args, 1, env, "Mod")
                if (n == BigInteger.ZERO) throw SymEngineException("Mod 的除数不能为 0")
                val r = m.mod(n.abs())
                (if (n.signum() < 0 && r != BigInteger.ZERO) r.add(n) else r).toString()
            }
            "Prime" -> {
                val n = bigArg(args, 0, env, "Prime")
                if (n < BigInteger.ONE || n > BigInteger.valueOf(100000)) {
                    throw SymEngineException("Prime 的序号超出范围")
                }
                nthPrime(n.toInt()).toString()
            }
            "PrimeQ" -> {
                val n = bigArg(args, 0, env, "PrimeQ")
                if (n >= BigInteger.valueOf(2) && n.isProbablePrime(50)) "True" else "False"
            }
            "NextPrime" -> {
                val n = bigArg(args, 0, env, "NextPrime")
                var c = if (n < BigInteger.valueOf(2)) BigInteger.valueOf(2) else n.add(BigInteger.ONE)
                while (!c.isProbablePrime(50)) c = c.add(BigInteger.ONE)
                c.toString()
            }
            "PrimePi" -> {
                val n = bigArg(args, 0, env, "PrimePi")
                if (n < BigInteger.valueOf(2)) "0" else {
                    val limit = if (n > BigInteger.valueOf(2_000_000)) 2_000_000 else n.toInt()
                    var count = 0
                    var c = 2
                    while (c <= limit) {
                        if (BigInteger.valueOf(c.toLong()).isProbablePrime(30)) count++
                        c++
                    }
                    count.toString()
                }
            }
            "FactorInteger" -> handleFactorInteger(args, env)
            "Divisors" -> {
                val n = bigArg(args, 0, env, "Divisors")
                if (n <= BigInteger.ZERO) throw SymEngineException("Divisors 需要正整数")
                if (n > BigInteger.valueOf(1_000_000_000L)) throw SymEngineException("Divisors 参数过大")
                val out = ArrayList<BigInteger>()
                var i = BigInteger.ONE
                while (i.multiply(i) <= n) {
                    if (n.mod(i) == BigInteger.ZERO) {
                        out.add(i)
                        val other = n.divide(i)
                        if (other != i) out.add(other)
                    }
                    i = i.add(BigInteger.ONE)
                }
                out.sort()
                formatList(out.map { it.toString() })
            }
            "EulerPhi" -> {
                val n = bigArg(args, 0, env, "EulerPhi")
                if (n <= BigInteger.ZERO) throw SymEngineException("EulerPhi 需要正整数")
                var result = n
                var x = n
                var p = BigInteger.valueOf(2)
                while (p.multiply(p) <= x) {
                    if (x.mod(p) == BigInteger.ZERO) {
                        result = result.divide(p).multiply(p.subtract(BigInteger.ONE))
                        while (x.mod(p) == BigInteger.ZERO) x = x.divide(p)
                    }
                    p = p.add(BigInteger.ONE)
                }
                if (x > BigInteger.ONE) result = result.divide(x).multiply(x.subtract(BigInteger.ONE))
                result.toString()
            }
            "MoebiusMu" -> {
                val n = bigArg(args, 0, env, "MoebiusMu")
                if (n <= BigInteger.ZERO) throw SymEngineException("MoebiusMu 需要正整数")
                if (n == BigInteger.ONE) return "1"
                var x = n
                var factors = 0
                var p = BigInteger.valueOf(2)
                while (p.multiply(p) <= x) {
                    if (x.mod(p) == BigInteger.ZERO) {
                        x = x.divide(p)
                        if (x.mod(p) == BigInteger.ZERO) return "0"
                        factors++
                        while (x.mod(p) == BigInteger.ZERO) x = x.divide(p)
                    }
                    p = p.add(BigInteger.ONE)
                }
                if (x > BigInteger.ONE) factors++
                if (factors % 2 == 0) "1" else "-1"
            }
            "DivisorSigma" -> {
                val k = bigArg(args, 0, env, "DivisorSigma")
                val n = bigArg(args, 1, env, "DivisorSigma")
                if (n <= BigInteger.ZERO) throw SymEngineException("DivisorSigma 需要正整数")
                var sum = BigInteger.ZERO
                var i = BigInteger.ONE
                while (i.multiply(i) <= n) {
                    if (n.mod(i) == BigInteger.ZERO) {
                        sum = sum.add(i.pow(k.toInt()))
                        val other = n.divide(i)
                        if (other != i) sum = sum.add(other.pow(k.toInt()))
                    }
                    i = i.add(BigInteger.ONE)
                }
                sum.toString()
            }
            "JacobiSymbol" -> {
                val a = bigArg(args, 0, env, "JacobiSymbol")
                val n = bigArg(args, 1, env, "JacobiSymbol")
                if (n.signum() <= 0 || n.testBit(0).not()) throw SymEngineException("JacobiSymbol 的第二参数需为正奇数")
                jacobiSymbol(a, n).toString()
            }
            "Multinomial" -> {
                val parts = args.flatMap { arg ->
                    val v = eval(arg, env)
                    if (isListString(v)) splitTopLevelList(v) else listOf(v)
                }.map {
                    toBigInteger(it) ?: throw SymEngineException("Multinomial 参数必须是非负整数")
                }
                if (parts.any { it.signum() < 0 }) throw SymEngineException("Multinomial 参数必须是非负整数")
                val total = parts.fold(BigInteger.ZERO) { acc, x -> acc.add(x) }
                if (total > BigInteger.valueOf(1000)) throw SymEngineException("Multinomial 参数过大")
                var out = factorial(total)
                for (p in parts) out = out.divide(factorial(p))
                out.toString()
            }
            "Fibonacci" -> fibBig(bigArg(args, 0, env, "Fibonacci")).toString()
            "LucasL" -> {
                val n = bigArg(args, 0, env, "LucasL")
                if (n.signum() < 0) throw SymEngineException("LucasL 需要非负整数")
                if (n == BigInteger.ZERO) "2" else {
                    fibBig(n.subtract(BigInteger.ONE)).add(fibBig(n.add(BigInteger.ONE))).toString()
                }
            }
            "BernoulliB" -> bernoulliB(bigArg(args, 0, env, "BernoulliB")).toExpr()
            "StirlingS1" -> stirling1(
                bigArg(args, 0, env, "StirlingS1"),
                bigArg(args, 1, env, "StirlingS1"),
            ).toString()
            "CatalanNumber" -> {
                val n = bigArg(args, 0, env, "CatalanNumber")
                if (n.signum() < 0 || n > BigInteger.valueOf(500)) throw SymEngineException("CatalanNumber 参数过大")
                binomial(n.multiply(BigInteger.valueOf(2)), n).divide(n.add(BigInteger.ONE)).toString()
            }
            "PartitionsP" -> partitionsP(bigArg(args, 0, env, "PartitionsP")).toString()
            "HarmonicNumber" -> {
                val n = bigArg(args, 0, env, "HarmonicNumber")
                if (n.signum() < 0 || n > BigInteger.valueOf(10000)) throw SymEngineException("HarmonicNumber 参数过大")
                var s = Frac(BigInteger.ZERO, BigInteger.ONE)
                var i = BigInteger.ONE
                while (i <= n) {
                    s = s + Frac(BigInteger.ONE, i)
                    i = i.add(BigInteger.ONE)
                }
                s.toExpr()
            }
            "Median", "Variance", "StandardDeviation", "Covariance", "Correlation",
            "Quantile", "Quartiles" -> handleStatistics(name, args, env)
            "Sum", "Product" -> handleSumProduct(name, args, env)
            "Series" -> handleSeries(args, env)
            "NSolve", "Roots", "FindRoot" -> handleEquation(name, args, env)
            "Det", "Inverse", "Transpose", "Eigenvalues", "Eigenvectors", "MatrixPower",
            "MatrixRank", "Tr", "Norm", "IdentityMatrix", "DiagonalMatrix", "RowReduce",
            "Dot", "LinearSolve" -> handleMatrix(name, args, env)
            "Numerator", "Denominator" -> {
                val v = eval(args[0], env)
                val pair = splitFraction(v)
                if (name == "Numerator") pair.first else pair.second
            }
            "HermiteH", "LaguerreL", "LegendreP", "ChebyshevT", "ChebyshevU" -> handleOrthogonal(name, args, env)
            else -> throw SymEngineException("暂不支持函数 $name")
        }

    private fun formatList(items: List<String>): String = "{" + items.joinToString(", ") + "}"

    private fun distinctItems(items: List<String>): List<String> {
        val out = ArrayList<String>()
        for (item in items) if (out.none { sameValue(it, item) }) out.add(item)
        return out
    }

    private fun sortItems(items: List<String>): List<String> = items.sortedWith(object : Comparator<String> {
        override fun compare(a: String, b: String): Int {
            val da = numericDouble(a)
            val db = numericDouble(b)
            return if (da != null && db != null) da.compareTo(db) else compareValues(a, b)
        }
    })

    private fun flattenNumericArgs(arg: String, env: Map<String, String>): List<String> {
        val v = eval(arg, env)
        return if (isListString(v)) splitTopLevelList(v) else listOf(v)
    }

    private fun bigArg(args: List<String>, index: Int, env: Map<String, String>, name: String): BigInteger {
        val raw = args.getOrNull(index) ?: throw SymEngineException("$name 缺少第 ${index + 1} 个参数")
        return toBigInteger(eval(raw, env))
            ?: throw SymEngineException("$name 的参数必须是整数：$raw")
    }

    private fun handleGcdLcm(name: String, args: List<String>, env: Map<String, String>): String {
        val vals = args.flatMap { flattenNumericArgs(it, env) }.map {
            toBigInteger(it) ?: throw SymEngineException("$name 的参数必须是整数：$it")
        }
        if (vals.isEmpty()) throw SymEngineException("$name 缺少参数")
        var acc = vals[0].abs()
        for (v in vals.drop(1)) {
            val b = v.abs()
            if (name == "GCD") {
                var x = acc
                var y = b
                while (y != BigInteger.ZERO) {
                    val t = x.mod(y)
                    x = y
                    y = t
                }
                acc = x
            } else {
                acc = if (acc == BigInteger.ZERO || b == BigInteger.ZERO) BigInteger.ZERO
                else acc.divide(acc.gcd(b)).multiply(b)
            }
        }
        return acc.toString()
    }

    private fun handleRange(args: List<String>, env: Map<String, String>): String {
        if (args.isEmpty()) throw SymEngineException("Range 缺少参数")
        val a: BigInteger
        val b: BigInteger
        val step: BigInteger
        if (args.size == 1) {
            a = BigInteger.ONE
            b = bigArg(args, 0, env, "Range")
            step = BigInteger.ONE
        } else {
            a = bigArg(args, 0, env, "Range")
            b = bigArg(args, 1, env, "Range")
            step = args.getOrNull(2)?.let {
                toBigInteger(eval(it, env)) ?: throw SymEngineException("Range 的步长必须是整数")
            } ?: BigInteger.ONE
        }
        if (step == BigInteger.ZERO) throw SymEngineException("Range 的步长不能为 0")
        val out = ArrayList<String>()
        var cur = a
        var count = 0
        while ((if (step.signum() > 0) cur <= b else cur >= b)) {
            if (++count > 10000) throw SymEngineException("Range 结果过长")
            out.add(cur.toString())
            cur = cur.add(step)
        }
        return formatList(out)
    }

    private fun handleTakeDrop(name: String, args: List<String>, env: Map<String, String>): String {
        val items = splitTopLevelList(eval(args[0], env))
        val spec = eval(args[1], env).trim()
        val result: List<String> = if (isListString(spec)) {
            val bounds = splitTopLevelList(spec).map {
                toBigInteger(it)?.toInt() ?: throw SymEngineException("$name 的边界必须是整数")
            }
            val start = (bounds[0] - 1).coerceIn(0, items.size)
            val end = (if (bounds.size > 1) bounds[1] else items.size).coerceIn(0, items.size)
            if (name == "Take") items.subList(start.coerceAtMost(end), end) else {
                (items.subList(0, start.coerceAtMost(end)) + items.subList(end, items.size))
            }
        } else {
            val n = toBigInteger(spec)?.toInt() ?: throw SymEngineException("$name 的参数必须是整数")
            if (name == "Take") {
                if (n >= 0) items.take(n) else items.takeLast(-n)
            } else {
                if (n >= 0) items.drop(n) else items.dropLast(-n)
            }
        }
        return formatList(result)
    }

    private fun evalPredicate(specRaw: String, item: String, env: Map<String, String>): Boolean {
        val spec = specRaw.trim()
        if (spec.contains("#")) {
            val body = spec.removeSuffix("&")
            return eval(body.replace("#", "($item)"), env) == "True"
        }
        when (spec) {
            "True" -> return true
            "False" -> return false
            "EvenQ" -> {
                val i = toBigInteger(item)
                if (i != null) return i.mod(BigInteger.valueOf(2)) == BigInteger.ZERO
                return numericDouble(item)?.let { kotlin.math.abs(it - kotlin.math.round(it)) < 1e-12 && kotlin.math.round(it).toLong() % 2L == 0L } ?: false
            }
            "OddQ" -> {
                val i = toBigInteger(item)
                if (i != null) return i.mod(BigInteger.valueOf(2)) != BigInteger.ZERO
            }
            "PrimeQ" -> {
                val i = toBigInteger(item)
                if (i != null) return i >= BigInteger.valueOf(2) && i.isProbablePrime(50)
            }
            "Positive" -> return numericDouble(item)?.let { it > 0 } ?: false
            "Negative" -> return numericDouble(item)?.let { it < 0 } ?: false
            "IntegerQ" -> return toBigInteger(item) != null
            "NumberQ", "NumericQ" -> return numericDouble(item) != null
        }
        val applied = eval("$spec[($item)]", env)
        return applied == "True"
    }

    private fun applyUnary(fnRaw: String, item: String, env: Map<String, String>): String {
        val fn = fnRaw.trim()
        if (fn.contains("#")) {
            val body = fn.removeSuffix("&")
            return eval(body.replace("#", "($item)"), env)
        }
        return eval("$fn[($item)]", env)
    }

    // ---- 复数 / 实数

    private fun handleComplex(name: String, args: List<String>, env: Map<String, String>): String {
        if (args.isEmpty()) throw SymEngineException("$name 缺少参数")
        val value = eval(args[0], env)
        if (name == "ComplexExpand") return value
        if (isListString(value)) {
            return "{" + splitTopLevelList(value).joinToString(", ") { handleComplex(name, listOf(it), env) } + "}"
        }
        val expr = if (isListString(value)) value else value.trim()
        return when (name) {
            "Conjugate" -> simplifyExpr(conjugateExpr(expr))
            "Re" -> simplifyExpr(symEval("(($expr)+(${conjugateExpr(expr)}))/2"))
            "Im" -> simplifyExpr(symEval("(($expr)-(${conjugateExpr(expr)}))/(2*I)"))
            "Arg" -> {
                val re = simplifyExpr(symEval("(($expr)+(${conjugateExpr(expr)}))/2"))
                val im = simplifyExpr(symEval("(($expr)-(${conjugateExpr(expr)}))/(2*I)"))
                val reD = numericDouble(re)
                val imD = numericDouble(im)
                when {
                    reD != null && imD != null && kotlin.math.abs(reD) < 1e-12 && imD > 0 -> "pi/2"
                    reD != null && imD != null && kotlin.math.abs(reD) < 1e-12 && imD < 0 -> "-pi/2"
                    reD != null && imD != null && kotlin.math.abs(imD) < 1e-12 && reD > 0 -> "0"
                    reD != null && imD != null && kotlin.math.abs(imD) < 1e-12 && reD < 0 -> "pi"
                    else -> simplifyExpr(symEval("atan2(($im),($re))"))
                }
            }
            else -> value
        }
    }

    private val IMAG_UNIT = Regex("(?<![A-Za-z0-9_])I(?![A-Za-z0-9_])")

    private fun conjugateExpr(expr: String): String {
        val replaced = IMAG_UNIT.replace(expr) { "(-I)" }
        return try {
            symEval(replaced)
        } catch (_: Throwable) {
            replaced
        }
    }

    private fun simplifyExpr(expr: String): String = try {
        SymEngineCore.callNative { SymEngineNative.nativeSimplify(expr) }
    } catch (_: Throwable) {
        symEval(expr)
    }

    // ---- 分数 / 统计

    private class Frac(val n: BigInteger, val d: BigInteger) {
        operator fun plus(o: Frac): Frac = norm(n.multiply(o.d).add(o.n.multiply(d)), d.multiply(o.d))
        operator fun minus(o: Frac): Frac = norm(n.multiply(o.d).subtract(o.n.multiply(d)), d.multiply(o.d))
        operator fun times(o: Frac): Frac = norm(n.multiply(o.n), d.multiply(o.d))
        operator fun div(o: Frac): Frac {
            if (o.n == BigInteger.ZERO) throw SymEngineException("除数为 0")
            return norm(n.multiply(o.d), d.multiply(o.n))
        }
        fun toExpr(): String = if (d == BigInteger.ONE) n.toString() else "$n/$d"

        companion object {
            fun norm(n0: BigInteger, d0: BigInteger): Frac {
                if (d0 == BigInteger.ZERO) throw SymEngineException("分母不能为 0")
                val sign = if (d0.signum() < 0) -1 else 1
                val nn = if (sign < 0) n0.negate() else n0
                val dd = if (sign < 0) d0.negate() else d0
                val g = nn.gcd(dd).let { if (it == BigInteger.ZERO) BigInteger.ONE else it }
                return Frac(nn.divide(g), dd.divide(g))
            }
            fun parse(raw: String): Frac? {
                val t = raw.trim().replace(" ", "")
                val slash = t.indexOf('/')
                if (slash > 0) {
                    val a = t.substring(0, slash).toBigIntegerOrNull() ?: return null
                    val b = t.substring(slash + 1).toBigIntegerOrNull() ?: return null
                    if (b == BigInteger.ZERO) return null
                    return norm(a, b)
                }
                t.toBigIntegerOrNull()?.let { return Frac(it, BigInteger.ONE) }
                if (!DECIMAL_LITERAL.matches(t)) return null
                return try {
                    val bd = BigDecimal(t).stripTrailingZeros()
                    val scale = maxOf(bd.scale(), 0)
                    norm(bd.unscaledValue(), BigInteger.TEN.pow(scale))
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    private fun handleStatistics(name: String, args: List<String>, env: Map<String, String>): String {
        fun listArg(i: Int): List<String> {
            val raw = args.getOrNull(i) ?: throw SymEngineException("$name 缺少第 ${i + 1} 个参数")
            return splitTopLevelList(eval(raw, env))
        }
        if (name == "Quantile" || name == "Quartiles") {
            val items = listArg(0)
            if (items.isEmpty()) throw SymEngineException("$name 的列表为空")
            val sorted = sortItems(items)
            fun qtile(q: Frac): String {
                val n = sorted.size
                if (n == 1) return sorted[0]
                val pos = q * Frac(BigInteger.valueOf((n - 1).toLong()), BigInteger.ONE)
                val lo = floorBig(pos)?.toInt() ?: throw SymEngineException("分位数计算失败")
                val frac = pos - Frac(BigInteger.valueOf(lo.toLong()), BigInteger.ONE)
                val a = Frac.parse(sorted[lo]) ?: throw SymEngineException("Quantile 仅支持数值列表")
                if (frac.n == BigInteger.ZERO || lo >= n - 1) return a.toExpr()
                val b = Frac.parse(sorted[lo + 1]) ?: throw SymEngineException("Quantile 仅支持数值列表")
                return (a * (Frac(BigInteger.ONE, BigInteger.ONE) - frac) + b * frac).toExpr()
            }
            if (name == "Quartiles") {
                return formatList(listOf(
                    qtile(Frac(BigInteger.ONE, BigInteger.valueOf(4))),
                    qtile(Frac(BigInteger.ONE, BigInteger.valueOf(2))),
                    qtile(Frac(BigInteger.valueOf(3), BigInteger.valueOf(4))),
                ))
            }
            val qRaw = eval(args[1], env)
            val q = Frac.parse(qRaw) ?: throw SymEngineException("Quantile 的分位数必须是数值：$qRaw")
            return qtile(q)
        }
        val items = listArg(0)
        if (items.isEmpty()) throw SymEngineException("$name 的列表为空")
        return when (name) {
            "Median" -> {
                val sorted = sortItems(items)
                val n = sorted.size
                if (n % 2 == 1) sorted[n / 2]
                else symEval("((${sorted[n / 2 - 1]})+(${sorted[n / 2]}))/2")
            }
            "Variance" -> varianceOf(items)
            "StandardDeviation" -> symEval("sqrt((${varianceOf(items)}))")
            "Covariance" -> {
                val other = listArg(1)
                covarianceOf(items, other)
            }
            "Correlation" -> {
                val other = listArg(1)
                val cov = covarianceOf(items, other)
                val vx = varianceOf(items)
                val vy = varianceOf(other)
                symEval("($cov)/sqrt(($vx)*($vy))")
            }
            else -> throw SymEngineException("暂不支持函数 $name")
        }
    }

    private fun meanOf(items: List<String>): String =
        symEval("(${sumItems(items)})/(${items.size})")

    private fun varianceOf(items: List<String>): String {
        if (items.size < 2) throw SymEngineException("方差至少需要 2 个数据")
        val mean = meanOf(items)
        val sq = items.joinToString("+") { "(($it)-($mean))^2" }
        return symEval("($sq)/${items.size - 1}")
    }

    private fun covarianceOf(xs: List<String>, ys: List<String>): String {
        if (xs.size != ys.size) throw SymEngineException("Covariance 的两个列表长度必须一致")
        if (xs.size < 2) throw SymEngineException("协方差至少需要 2 个数据")
        val mx = meanOf(xs)
        val my = meanOf(ys)
        val prod = xs.indices.joinToString("+") { "((${xs[it]})-($mx))*((${ys[it]})-($my))" }
        return symEval("($prod)/${xs.size - 1}")
    }

    private fun floorBig(q: Frac): BigInteger {
        val (quot, rem) = q.n.divideAndRemainder(q.d)
        return if (rem.signum() < 0) quot.subtract(BigInteger.ONE) else quot
    }

    // ---- 求和 / 乘积 / 级数 / 方程

    private fun handleSumProduct(name: String, args: List<String>, env: Map<String, String>): String {
        if (args.size < 2) throw SymEngineException("$name 需要表达式和迭代器")
        val iter = stripBraces(args[1]) ?: throw SymEngineException("$name 迭代器必须形如 {k,a,b}")
        val parts = splitTopLevel(iter, ',')
        if (parts.size < 3) throw SymEngineException("$name 迭代器参数不足")
        val varName = parts[0].trim()
        if (!IDENT.matches(varName)) throw SymEngineException("迭代变量不合法：$varName")
        val a = toBigInteger(eval(parts[1], env))
            ?: throw SymEngineException("$name 起点必须是整数")
        val b = toBigInteger(eval(parts[2], env))
            ?: throw SymEngineException("$name 终点必须是整数")
        val step = parts.getOrNull(3)?.let {
            toBigInteger(eval(it, env)) ?: throw SymEngineException("$name 步长必须是整数")
        } ?: BigInteger.ONE
        if (step == BigInteger.ZERO) throw SymEngineException("$name 步长不能为 0")
        val terms = ArrayList<String>()
        var cur = a
        var count = 0
        while ((if (step.signum() > 0) cur <= b else cur >= b)) {
            if (++count > 10000) throw SymEngineException("$name 迭代次数超过上限")
            val inner = env.toMutableMap()
            inner[varName] = cur.toString()
            terms.add(eval(args[0], inner))
            cur = cur.add(step)
        }
        return if (name == "Sum") {
            if (terms.isEmpty()) "0" else symEval("(" + sumItems(terms) + ")")
        } else {
            if (terms.isEmpty()) "1" else symEval(terms.joinToString("*") { "($it)" })
        }
    }

    private fun handleSeries(args: List<String>, env: Map<String, String>): String {
        if (args.size < 2) throw SymEngineException("Series 需要表达式和展开点")
        val spec = stripBraces(args[1]) ?: throw SymEngineException("Series 展开点必须形如 {x,x0,n}")
        val parts = splitTopLevel(spec, ',')
        if (parts.size < 3) throw SymEngineException("Series 展开点参数不足")
        val varName = parts[0].trim()
        if (!IDENT.matches(varName)) throw SymEngineException("Series 变量不合法：$varName")
        val x0 = eval(parts[1], env)
        val n = toBigInteger(eval(parts[2], env))?.toInt()
            ?: throw SymEngineException("Series 阶数必须是整数")
        if (n < 0 || n > 30) throw SymEngineException("Series 阶数超出范围")
        var deriv = eval(args[0], env)
        val terms = ArrayList<String>()
        for (k in 0..n) {
            val substituted = try {
                val out = SymEngineNative.nativeSubs(deriv, varName, x0)
                if (out.startsWith("ERROR")) deriv else symEval(out.replace("**", "^"))
            } catch (_: Throwable) {
                deriv
            }
            val denom = factorial(BigInteger.valueOf(k.toLong())).toString()
            val coeff = symEval("(($substituted)/($denom))")
            val dx = if (x0.trim() == "0") "($varName)" else "($varName-($x0))"
            terms.add(if (k == 0) coeff else symEval("($coeff)*($dx)^$k"))
            if (k < n) {
                deriv = SymEngineCore.callNative { SymEngineNative.nativeDiff(deriv, varName) }
            }
        }
        return symEval("(" + sumItems(terms) + ")")
    }

    private fun solveRoots(eqRaw: String, varRaw: String, env: Map<String, String>): Pair<String, List<String>> {
        val varName = eval(varRaw, env).trim()
        if (!IDENT.matches(varName)) throw SymEngineException("求解变量必须是单个符号：$varName")
        val parts = splitTopLevelToken(eqRaw, "==")
        val lhs = eval(parts!!.first, env)
        val rhs = eval(parts.second, env)
        val equation = symEval("($lhs)-($rhs)")
        val out = SymEngineCore.callNative { SymEngineNative.nativeSolve(equation, varName) }
        val roots = if (isListString(out)) splitTopLevelList(out) else listOf(out.trim())
        return varName to roots
    }

    private fun handleEquation(name: String, args: List<String>, env: Map<String, String>): String {
        if (args.size < 2) throw SymEngineException("$name 需要方程和变量")
        if (name == "FindRoot") {
            val spec = stripBraces(args[1]) ?: throw SymEngineException("FindRoot 需要 {x, 初值}")
            val parts = splitTopLevel(spec, ',')
            val varName = parts[0].trim()
            if (!IDENT.matches(varName)) throw SymEngineException("FindRoot 变量不合法")
            var x = numericDouble(eval(parts.getOrNull(1) ?: "1", env))
                ?: throw SymEngineException("FindRoot 初值必须是数值")
            val eqParts = splitTopLevelToken(args[0], "==")
                ?: throw SymEngineException("FindRoot 需要等式")
            val lhs = eval(eqParts.first, env)
            val rhs = eval(eqParts.second, env)
            val fExpr = symEval("($lhs)-($rhs)")
            val dfExpr = SymEngineCore.callNative { SymEngineNative.nativeDiff(fExpr, varName) }
            fun valueAt(expr: String, xv: Double): Double? {
                val sub = SymEngineNative.nativeSubs(expr, varName, xv.toString())
                if (sub.startsWith("ERROR")) return null
                val parsed = runCatching { symEval(sub.replace("**", "^")) }.getOrNull() ?: return null
                return numericDouble(parsed)
            }
            var iter = 0
            while (iter++ < 100) {
                val f = valueAt(fExpr, x) ?: break
                val df = valueAt(dfExpr, x) ?: break
                if (kotlin.math.abs(f) < 1e-13) break
                if (df == 0.0) break
                x -= f / df
            }
            return "{${varName} -> ${BigDecimal.valueOf(x).stripTrailingZeros().toPlainString()}}"
        }
        if (args.size >= 2 && name == "NSolve") {
            val (varName, roots) = solveRoots(args[0], args[1], env)
            if (varName.isEmpty()) throw SymEngineException("NSolve 变量不合法")
            val nums = roots.map { root ->
                runCatching { SymEngineCore.evalfExpression(root, 15) }.getOrElse { root }
            }
            return formatList(nums)
        }
        val (varName, roots) = solveRoots(args[0], args[1], env)
        if (roots.isEmpty()) return "{}"
        return formatList(roots.map { "$varName -> $it" })
    }

    // ---- 矩阵

    private fun handleMatrix(name: String, args: List<String>, env: Map<String, String>): String {
        return when (name) {
            "IdentityMatrix" -> {
                val n = bigArg(args, 0, env, name).toInt()
                if (n < 0 || n > 20) throw SymEngineException("IdentityMatrix 阶数超出范围")
                return matrixText(List(n) { r -> List(n) { c -> if (r == c) "1" else "0" } })
            }
            "DiagonalMatrix" -> {
                val diag = splitTopLevelList(eval(args[0], env))
                val n = diag.size
                return matrixText(List(n) { r -> List(n) { c -> if (r == c) diag[r] else "0" } })
            }
            "Norm" -> {
                val v = eval(args[0], env)
                val items = if (isListString(v)) {
                    val outer = splitTopLevelList(v)
                    if (outer.any { isListString(it) }) outer.flatMap { splitTopLevelList(it) } else outer
                } else listOf(v)
                val sumSq = items.joinToString("+") { "(($it)^2)" }
                return symEval("sqrt($sumSq)")
            }
            "Tr" -> {
                val m = matrixArg(args, 0, env, name)
                val n = minOf(m.size, m[0].size)
                return symEval("(" + (0 until n).joinToString("+") { "(${m[it][it]})" } + ")")
            }
            "Transpose" -> return matrixText(transpose(matrixArg(args, 0, env, name)))
            "Det" -> return determinant(matrixArg(args, 0, env, name))
            "MatrixRank" -> {
                val m = matrixArg(args, 0, env, name)
                return rref(m).second.size.toString()
            }
            "RowReduce" -> return matrixText(rref(matrixArg(args, 0, env, name)).first)
            "Inverse" -> return matrixText(inverseMatrix(matrixArg(args, 0, env, name)))
            "MatrixPower" -> {
                val base = matrixArg(args, 0, env, name)
                val exp = bigArg(args, 1, env, name)
                if (exp.signum() < 0 || exp > BigInteger.valueOf(20)) throw SymEngineException("MatrixPower 指数需为 0..20")
                var result = identityOf(base.size)
                var b = base
                var e = exp.toInt()
                while (e > 0) {
                    if ((e and 1) == 1) result = matMul(result, b)
                    e = e shr 1
                    if (e > 0) b = matMul(b, b)
                }
                return matrixText(result)
            }
            "Eigenvalues" -> {
                val m = matrixArg(args, 0, env, name)
                if (m.size == 1) return "{" + m[0][0] + "}"
                if (isDiagonal(m)) return formatList(sortItems((0 until m.size).map { m[it][it] }))
                if (m.size == 2) {
                    val a = m[0][0]; val b = m[0][1]; val c = m[1][0]; val d = m[1][1]
                    val t = symEval("($a)+($d)")
                    val det = symEval("($a)*($d)-($b)*($c)")
                    val disc = symEval("($t)^2-4*($det)")
                    val sq = symEval("sqrt(($disc))")
                    val r1 = symEval("(($t)+($sq))/2")
                    val r2 = symEval("(($t)-($sq))/2")
                    return formatList(listOf(r1, r2))
                }
                throw SymEngineException("Eigenvalues 仅支持对角矩阵或 2x2 矩阵")
            }
            "Eigenvectors" -> {
                val m = matrixArg(args, 0, env, name)
                if (isDiagonal(m)) return matrixText(identityOf(m.size))
                throw SymEngineException("Eigenvectors 仅支持对角矩阵")
            }
            "LinearSolve" -> {
                val a = matrixArg(args, 0, env, name)
                val bVal = eval(args[1], env)
                val bOuter = splitTopLevelList(bVal)
                val isVector = bOuter.none { isListString(it) }
                val rhs = if (isVector) bOuter.map { listOf(it) } else bOuter.map { splitTopLevelList(it) }
                if (rhs.size != a.size) throw SymEngineException("LinearSolve 的常数项行数不匹配")
                val aug = a.mapIndexed { i, row -> row + rhs[i] }
                val (reduced, pivots) = rref(aug)
                val n = a[0].size
                if (pivots.size < n) throw SymEngineException("LinearSolve 系数矩阵奇异")
                if (isVector) {
                    val sol = (0 until n).map { i -> reduced[i][n] }
                    return formatList(sol)
                }
                return matrixText(reduced.map { row -> row.drop(n) })
            }
            "Dot" -> {
                val av = eval(args[0], env)
                val bv = eval(args[1], env)
                val aItems = splitTopLevelList(av)
                val bItems = splitTopLevelList(bv)
                val aMat = aItems.any { isListString(it) }
                val bMat = bItems.any { isListString(it) }
                return when {
                    aMat && bMat -> matrixText(matMul(aItems.map { splitTopLevelList(it) }, bItems.map { splitTopLevelList(it) }))
                    aMat && !bMat -> formatList(matVec(aItems.map { splitTopLevelList(it) }, bItems))
                    !aMat && bMat -> formatList(vecMat(aItems, bItems.map { splitTopLevelList(it) }))
                    else -> symEval("(" + aItems.indices.joinToString("+") { "(${aItems[it]})*(${bItems[it]})" } + ")")
                }
            }
            else -> throw SymEngineException("暂不支持函数 $name")
        }
    }

    private fun matrixText(rows: List<List<String>>): String =
        "{" + rows.joinToString(", ") { row -> "{" + row.joinToString(", ") + "}" } + "}"

    private fun matrixArg(args: List<String>, index: Int, env: Map<String, String>, name: String): List<List<String>> {
        val raw = args.getOrNull(index) ?: throw SymEngineException("$name 缺少矩阵参数")
        val v = eval(raw, env)
        val outer = splitTopLevelList(v)
        if (outer.isEmpty() || outer.any { !isListString(it) }) throw SymEngineException("$name 需要二维矩阵")
        val rows = outer.map { splitTopLevelList(it) }
        val cols = rows[0].size
        if (rows.any { it.size != cols }) throw SymEngineException("$name 的矩阵各行长度不一致")
        return rows
    }

    private fun identityOf(n: Int): List<List<String>> =
        List(n) { r -> List(n) { c -> if (r == c) "1" else "0" } }

    private fun isDiagonal(m: List<List<String>>): Boolean {
        if (m.isEmpty() || m.size != m[0].size) return false
        for (r in m.indices) for (c in m.indices) if (r != c && !isZeroExpr(m[r][c])) return false
        return true
    }

    private fun isZeroExpr(expr: String): Boolean {
        val t = expr.trim()
        if (t == "0" || t == "0.0") return true
        val d = numericDouble(t)
        return d != null && kotlin.math.abs(d) < 1e-12
    }

    private fun transpose(m: List<List<String>>): List<List<String>> =
        if (m.isEmpty()) m else List(m[0].size) { c -> List(m.size) { r -> m[r][c] } }

    private fun matMul(a: List<List<String>>, b: List<List<String>>): List<List<String>> {
        if (a.isEmpty() || b.isEmpty()) throw SymEngineException("矩阵为空")
        if (a[0].size != b.size) throw SymEngineException("矩阵乘法维度不匹配")
        return List(a.size) { r ->
            List(b[0].size) { c ->
                symEval("(" + (0 until b.size).joinToString("+") { "(${a[r][it]})*(${b[it][c]})" } + ")")
            }
        }
    }

    private fun matVec(a: List<List<String>>, v: List<String>): List<String> {
        if (a[0].size != v.size) throw SymEngineException("矩阵向量维度不匹配")
        return a.map { row -> symEval("(" + row.indices.joinToString("+") { "(${row[it]})*(${v[it]})" } + ")") }
    }

    private fun vecMat(v: List<String>, a: List<List<String>>): List<String> {
        if (v.size != a.size) throw SymEngineException("向量矩阵维度不匹配")
        return List(a[0].size) { c -> symEval("(" + v.indices.joinToString("+") { "(${v[it]})*(${a[it][c]})" } + ")") }
    }

    private fun determinant(m: List<List<String>>): String {
        val n = m.size
        if (n == 0 || m.any { it.size != n }) throw SymEngineException("Det 需要方阵")
        if (n == 1) return m[0][0]
        if (n == 2) return symEval("(${m[0][0]})*(${m[1][1]})-(${m[0][1]})*(${m[1][0]})")
        if (n > 6) throw SymEngineException("Det 矩阵阶数过大")
        val terms = ArrayList<String>()
        for (c in 0 until n) {
            if (isZeroExpr(m[0][c])) continue
            val minor = m.drop(1).map { row -> row.filterIndexed { j, _ -> j != c } }
            val sign = if (c % 2 == 0) "+" else "-"
            terms.add("$sign(${m[0][c]})*(${determinant(minor)})")
        }
        return if (terms.isEmpty()) "0" else symEval("(" + terms.joinToString("+") + ")")
    }

    private fun rref(input: List<List<String>>): Pair<List<List<String>>, List<Int>> {
        if (input.isEmpty()) throw SymEngineException("矩阵为空")
        val m = input.size
        val n = input[0].size
        val a = input.map { it.toMutableList() }.toMutableList()
        val pivots = ArrayList<Int>()
        var row = 0
        for (col in 0 until n) {
            if (row >= m) break
            var sel = -1
            var best = 0.0
            for (i in row until m) {
                if (!isZeroExpr(a[i][col])) {
                    val v = kotlin.math.abs(numericDouble(a[i][col]) ?: 1.0)
                    if (sel < 0 || v > best) {
                        sel = i
                        best = v
                    }
                }
            }
            if (sel < 0) continue
            val tmp = a[row]
            a[row] = a[sel]
            a[sel] = tmp
            val pivot = a[row][col]
            for (j in 0 until n) a[row][j] = symEval("(${a[row][j]})/($pivot)")
            for (i in 0 until m) {
                if (i == row) continue
                val factor = a[i][col]
                if (!isZeroExpr(factor)) {
                    for (j in 0 until n) {
                        a[i][j] = symEval("(${a[i][j]})-($factor)*(${a[row][j]})")
                    }
                }
            }
            pivots.add(col)
            row++
        }
        return a to pivots
    }

    private fun inverseMatrix(m: List<List<String>>): List<List<String>> {
        val n = m.size
        if (n == 0 || m.any { it.size != n }) throw SymEngineException("Inverse 需要方阵")
        val aug = m.mapIndexed { i, row -> row + identityOf(n)[i] }
        val (reduced, pivots) = rref(aug)
        if (pivots.size < n) throw SymEngineException("Inverse 矩阵奇异")
        return reduced.map { it.drop(n) }
    }

    // ---- 分数 / 数论 / 正交多项式

    private fun splitFraction(expr: String): Pair<String, String> {
        val t = expr.trim()
        var depth = 0
        var slash = -1
        for (i in t.indices) {
            when (t[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                '/' -> if (depth == 0) slash = i
            }
        }
        if (slash < 0) return t to "1"
        var num = t.substring(0, slash).trim()
        var den = t.substring(slash + 1).trim()
        if (num.startsWith("(") && num.endsWith(")") && matchingClose(num, 0, '(', ')') == num.length - 1) {
            num = num.substring(1, num.length - 1).trim()
        }
        if (den.startsWith("(") && den.endsWith(")") && matchingClose(den, 0, '(', ')') == den.length - 1) {
            den = den.substring(1, den.length - 1).trim()
        }
        return num to den
    }

    private fun nthPrime(n: Int): BigInteger {
        if (n <= 0) throw SymEngineException("Prime 的序号必须为正整数")
        var count = 0
        var c = BigInteger.valueOf(2)
        while (true) {
            if (c.isProbablePrime(50)) {
                count++
                if (count == n) return c
            }
            c = c.add(BigInteger.ONE)
        }
    }

    private fun fibBig(n: BigInteger): BigInteger {
        if (n.signum() < 0) throw SymEngineException("Fibonacci 需要非负整数")
        if (n > BigInteger.valueOf(100000)) throw SymEngineException("Fibonacci 参数过大")
        var a = BigInteger.ZERO
        var b = BigInteger.ONE
        var i = BigInteger.ZERO
        while (i < n) {
            val t = a.add(b)
            a = b
            b = t
            i = i.add(BigInteger.ONE)
        }
        return a
    }

    private fun stirling1(n: BigInteger, k: BigInteger): BigInteger {
        if (n.signum() < 0 || k.signum() < 0) throw SymEngineException("StirlingS1 需要非负整数")
        if (n > BigInteger.valueOf(300)) throw SymEngineException("StirlingS1 参数过大")
        val nn = n.toInt()
        val kk = k.toInt()
        if (k > n) return BigInteger.ZERO
        val dp = Array(kk + 1) { BigInteger.ZERO }
        dp[0] = BigInteger.ONE
        for (i in 1..nn) {
            for (j in minOf(i, kk) downTo 1) {
                dp[j] = dp[j - 1].subtract(BigInteger.valueOf((i - 1).toLong()).multiply(dp[j]))
            }
            dp[0] = BigInteger.ZERO
        }
        return dp[kk]
    }

    private fun bernoulliB(n: BigInteger): Frac {
        if (n.signum() < 0 || n > BigInteger.valueOf(200)) throw SymEngineException("BernoulliB 参数过大")
        val nn = n.toInt()
        val b = ArrayList<Frac>()
        b.add(Frac(BigInteger.ONE, BigInteger.ONE))
        for (m in 1..nn) {
            var s = Frac(BigInteger.ZERO, BigInteger.ONE)
            for (k in 0 until m) {
                s = s + Frac(binomial(BigInteger.valueOf((m + 1).toLong()), BigInteger.valueOf(k.toLong())), BigInteger.ONE) * b[k]
            }
            b.add(s * Frac(BigInteger.valueOf(-1), BigInteger.valueOf((m + 1).toLong())))
        }
        return b[nn]
    }

    private fun partitionsP(n: BigInteger): BigInteger {
        if (n.signum() < 0) throw SymEngineException("PartitionsP 需要非负整数")
        if (n > BigInteger.valueOf(5000)) throw SymEngineException("PartitionsP 参数过大")
        val nn = n.toInt()
        val p = Array(nn + 1) { BigInteger.ZERO }
        p[0] = BigInteger.ONE
        for (i in 1..nn) for (j in i..nn) p[j] = p[j].add(p[j - i])
        return p[nn]
    }

    private fun jacobiSymbol(a0: BigInteger, n0: BigInteger): Int {
        var a = a0.mod(n0)
        var n = n0
        var result = 1
        while (a != BigInteger.ZERO) {
            while (a.mod(BigInteger.valueOf(2)) == BigInteger.ZERO) {
                a = a.divide(BigInteger.valueOf(2))
                val r = n.mod(BigInteger.valueOf(8)).toInt()
                if (r == 3 || r == 5) result = -result
            }
            val tmp = a
            a = n
            n = tmp
            if (a.mod(BigInteger.valueOf(4)).toInt() == 3 && n.mod(BigInteger.valueOf(4)).toInt() == 3) {
                result = -result
            }
            a = a.mod(n)
        }
        return if (n == BigInteger.ONE) result else 0
    }

    private fun handleFactorInteger(args: List<String>, env: Map<String, String>): String {
        val n0 = bigArg(args, 0, env, "FactorInteger")
        if (n0 == BigInteger.ZERO) throw SymEngineException("FactorInteger 不接受 0")
        val n = n0.abs()
        if (n > BigInteger.valueOf(1_000_000_000_000L)) throw SymEngineException("FactorInteger 参数过大")
        val factors = ArrayList<String>()
        var x = n
        var p = BigInteger.valueOf(2)
        while (p.multiply(p) <= x) {
            var e = 0
            while (x.mod(p) == BigInteger.ZERO) {
                x = x.divide(p)
                e++
            }
            if (e > 0) factors.add("{${if (n0.signum() < 0 && factors.isEmpty()) "-$p" else p.toString()}, $e}")
            p = if (p == BigInteger.valueOf(2)) BigInteger.valueOf(3) else p.add(BigInteger.valueOf(2))
        }
        if (x > BigInteger.ONE) {
            val prime = if (n0.signum() < 0 && factors.isEmpty()) x.negate().toString() else x.toString()
            factors.add("{$prime, 1}")
        }
        return formatList(factors)
    }

    private fun handleOrthogonal(name: String, args: List<String>, env: Map<String, String>): String {
        if (args.size < 2) throw SymEngineException("$name 需要阶数和变量")
        val n0 = bigArg(args, 0, env, name)
        if (n0.signum() < 0 || n0 > BigInteger.valueOf(50)) throw SymEngineException("$name 阶数超出范围")
        val n = n0.toInt()
        val x = eval(args[1], env)
        fun poly(expr: String) = symEval(expr)
        return when (name) {
            "HermiteH" -> {
                var p0 = "1"
                var p1 = "(2*($x))"
                if (n == 0) return p0
                if (n == 1) return p1
                for (k in 2..n) {
                    val p2 = poly("(2*($x))*($p1) - 2*${k - 1}*($p0)")
                    p0 = p1; p1 = p2
                }
                p1
            }
            "LaguerreL" -> {
                var p0 = "1"
                var p1 = "(1-($x))"
                if (n == 0) return p0
                if (n == 1) return p1
                for (k in 2..n) {
                    val p2 = poly("((2*$k - 1 - ($x))*($p1) - ${k - 1}*($p0))/($k)")
                    p0 = p1; p1 = p2
                }
                p1
            }
            "LegendreP" -> {
                var p0 = "1"
                var p1 = "($x)"
                if (n == 0) return p0
                if (n == 1) return p1
                for (k in 2..n) {
                    val p2 = poly("((2*$k - 1)*($x)*($p1) - ${k - 1}*($p0))/($k)")
                    p0 = p1; p1 = p2
                }
                p1
            }
            "ChebyshevT" -> {
                var p0 = "1"
                var p1 = "($x)"
                if (n == 0) return p0
                if (n == 1) return p1
                for (k in 2..n) {
                    val p2 = poly("2*($x)*($p1) - ($p0)")
                    p0 = p1; p1 = p2
                }
                p1
            }
            "ChebyshevU" -> {
                var p0 = "1"
                var p1 = "(2*($x))"
                if (n == 0) return p0
                if (n == 1) return p1
                for (k in 2..n) {
                    val p2 = poly("2*($x)*($p1) - ($p0)")
                    p0 = p1; p1 = p2
                }
                p1
            }
            else -> throw SymEngineException("暂不支持函数 $name")
        }
    }

    // ------------------------------------------------------------------ 列表 / 标量工具

    private fun evalList(raw: String, env: Map<String, String>): String {
        val inner = raw.trim().removePrefix("{").removeSuffix("}")
        if (inner.isBlank()) return "{}"
        val items = splitTopLevel(inner, ',').map { eval(it, env) }
        return "{" + items.joinToString(", ") + "}"
    }

    private fun evalTable(expr: String, iterators: List<String>, env: Map<String, String>): String {
        if (iterators.isEmpty()) return eval(expr, env)
        val iter = iterators[0]
        val body = stripBraces(iter) ?: throw SymEngineException("Table 迭代器必须形如 {i,a,b}")
        val parts = splitTopLevel(body, ',')
        if (parts.size < 2) throw SymEngineException("Table 迭代器参数不足：$iter")
        val varName = parts[0].trim()
        if (!IDENT.matches(varName)) throw SymEngineException("Table 迭代变量不合法：$varName")
        val startVal: BigInteger
        val endVal: BigInteger
        val stepVal: BigInteger
        if (parts.size == 2) {
            startVal = BigInteger.ONE
            endVal = toBigInteger(eval(parts[1], env))
                ?: throw SymEngineException("Table 上界必须是整数：${parts[1]}")
            stepVal = BigInteger.ONE
        } else {
            startVal = toBigInteger(eval(parts[1], env))
                ?: throw SymEngineException("Table 起点必须是整数：${parts[1]}")
            endVal = toBigInteger(eval(parts[2], env))
                ?: throw SymEngineException("Table 终点必须是整数：${parts[2]}")
            stepVal = parts.getOrNull(3)?.let {
                toBigInteger(eval(it, env))
                    ?: throw SymEngineException("Table 步长必须是整数：$it")
            } ?: BigInteger.ONE
        }
        if (stepVal == BigInteger.ZERO) throw SymEngineException("Table 步长不能为 0")
        val results = mutableListOf<String>()
        var i = startVal
        var count = 0
        while ((if (stepVal.signum() > 0) i <= endVal else i >= endVal)) {
            if (++count > 10000) throw SymEngineException("Table 迭代次数超过上限")
            val inner = env.toMutableMap()
            inner[varName] = i.toString()
            results.add(evalTable(expr, iterators.drop(1), inner))
            i = i.add(stepVal)
        }
        return "{" + results.joinToString(", ") + "}"
    }

    private fun evalN(value: String, digits: Int): String {
        val t = value.trim()
        if (isListString(t)) {
            val items = splitTopLevelList(t)
            return "{" + items.joinToString(", ") { evalN(it, digits) } + "}"
        }
        if (DECIMAL_LITERAL.matches(t)) return t
        if (t == "True" || t == "False") return t
        return try {
            SymEngineCore.evalfExpression(t, digits)
        } catch (_: Exception) {
            t
        }
    }

    private fun rationalizeDecimal(raw: String): String {
        val t = raw.trim()
        if (!DECIMAL_LITERAL.matches(t) || (!t.contains('.') && !t.contains('e') && !t.contains('E'))) {
            return t
        }
        return runCatching {
            val bd = BigDecimal(t).stripTrailingZeros()
            val scale = maxOf(bd.scale(), 0)
            if (scale == 0) {
                bd.toBigIntegerExact().toString()
            } else {
                val num = bd.unscaledValue()
                val den = BigInteger.TEN.pow(scale)
                val g = num.gcd(den)
                val n = num.divide(g)
                val d = den.divide(g)
                if (d == BigInteger.ONE) n.toString() else "$n/$d"
            }
        }.getOrDefault(t)
    }

    private fun mapScalar(value: String, fn: (String) -> String): String {
        val t = value.trim()
        if (!isListString(t)) return fn(t)
        return "{" + splitTopLevelList(t).joinToString(", ") { mapScalar(it, fn) } + "}"
    }

    private fun roundScalar(value: String, step: String?): String {
        val x = numericDouble(value) ?: throw SymEngineException("Round 的参数不是实数：$value")
        if (step == null) {
            return BigDecimal.valueOf(x).setScale(0, RoundingMode.HALF_UP).toPlainString()
        }
        val s = numericDouble(step)
            ?: throw SymEngineException("Round 的步长不是实数：$step")
        if (s == 0.0) throw SymEngineException("Round 的步长不能为 0")
        val xd = BigDecimal.valueOf(x)
        val sd = BigDecimal.valueOf(s)
        val q = xd.divide(sd, 18, RoundingMode.HALF_UP).setScale(0, RoundingMode.HALF_UP)
        val result = q.multiply(sd).stripTrailingZeros()
        return if (result.scale() < 0) result.setScale(0).toPlainString() else result.toPlainString()
    }

    private fun sumList(list: String): String {
        val items = splitTopLevelList(list)
        if (items.isEmpty()) return "0"
        return symEval("(${sumItems(items)})")
    }

    private fun sumItems(items: List<String>): String =
        items.joinToString("+") { "(${it.trim()})" }

    private fun flattenItems(list: String, depth: Int): List<String> {
        if (depth <= 0) return listOf(list)
        val out = mutableListOf<String>()
        for (item in splitTopLevelList(list)) {
            if (isListString(item)) out.addAll(flattenItems(item, depth - 1)) else out.add(item)
        }
        return out
    }

    internal fun parseInteger(expr: String): BigInteger? = toBigInteger(expr)

    internal fun factorialValue(n: BigInteger): BigInteger = factorial(n)

    internal fun binomialValue(n: BigInteger, k: BigInteger): BigInteger = binomial(n, k)

    internal fun stirling2Value(n: BigInteger, k: BigInteger): BigInteger = stirling2(n, k)

    private fun parseBindings(rawArg: String, allowBare: Boolean): List<Pair<String, String?>> {
        val inner = stripBraces(rawArg)
            ?: throw SymEngineException("绑定参数必须是 {...} 列表")
        if (inner.isBlank()) return emptyList()
        return splitTopLevel(inner, ',').map { item ->
            val t = item.trim()
            val assignment = findTopLevelAssignment(t)
            if (assignment == null) {
                if (!allowBare) throw SymEngineException("绑定缺少 =：$t")
                val name = t.trim()
                if (!IDENT.matches(name)) throw SymEngineException("局部变量名不合法：$name")
                name to (null as String?)
            } else {
                val name = assignment.first.trim()
                if (!IDENT.matches(name)) throw SymEngineException("绑定变量名不合法：$name")
                name to assignment.third.trim()
            }
        }
    }

    private var localCounter = 0L

    private fun freshSymbol(name: String): String {
        val clean = name.filter { it.isLetterOrDigit() }
        localCounter++
        return "zz${localCounter}${clean.ifEmpty { "v" }}"
    }

    // ------------------------------------------------------------------ SymEngine 标量桥接

    private fun symEval(expr: String): String =
        SymEngineCore.callNative { SymEngineNative.nativeEval(expr) }

    private fun sameValue(a: String, b: String): Boolean {
        val ta = a.trim()
        val tb = b.trim()
        if (ta == tb) return true
        val da = numericDouble(ta)
        val db = numericDouble(tb)
        if (da != null && db != null) {
            return kotlin.math.abs(da - db) <= 1e-12 * (1.0 + kotlin.math.abs(da))
        }
        if (da != null || db != null) return false
        val diff = runCatching { symEval("($ta)-($tb)") }.getOrNull() ?: return false
        if (diff.trim() == "0") return true
        val d = numericDouble(diff) ?: return false
        return kotlin.math.abs(d) <= 1e-12
    }

    private fun compareValues(a: String, b: String): Int {
        val ta = a.trim()
        val tb = b.trim()
        if (ta == tb) return 0
        val da = numericDouble(ta)
        val db = numericDouble(tb)
        if (da != null && db != null) {
            return when {
                da < db - 1e-12 -> -1
                da > db + 1e-12 -> 1
                else -> 0
            }
        }
        val diff = runCatching { symEval("($ta)-($tb)") }.getOrNull() ?: return ta.compareTo(tb)
        if (diff.trim() == "0") return 0
        val d = numericDouble(diff) ?: return ta.compareTo(tb)
        return when {
            d < -1e-12 -> -1
            d > 1e-12 -> 1
            else -> 0
        }
    }

    private fun numericDouble(raw: String): Double? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        t.toDoubleOrNull()?.let { return it }
        val frac = FRACTION_LITERAL.matchEntire(t)
        if (frac != null) {
            val num = frac.groupValues[1].toDoubleOrNull()
            val den = frac.groupValues[2].toDoubleOrNull()
            if (num != null && den != null && den != 0.0) return num / den
        }
        return try {
            SymEngineCore.evalfExpression(t, 17).trim().toDoubleOrNull()
        } catch (_: Throwable) {
            null
        }
    }

    private fun toBigInteger(raw: String): BigInteger? {
        val t = raw.trim()
        if (INTEGER_LITERAL.matches(t)) return t.toBigIntegerOrNull()
        val d = numericDouble(t) ?: return null
        if (!d.isFinite()) return null
        val bd = BigDecimal.valueOf(d)
        return try {
            bd.toBigIntegerExact()
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun stirling2(n: BigInteger, k: BigInteger): BigInteger {
        if (n.signum() < 0 || k.signum() < 0) return BigInteger.ZERO
        if (n == BigInteger.ZERO) return if (k == BigInteger.ZERO) BigInteger.ONE else BigInteger.ZERO
        if (k == BigInteger.ZERO) return BigInteger.ZERO
        if (n > BigInteger.valueOf(500) || k > BigInteger.valueOf(500)) {
            throw SymEngineException("StirlingS2 参数过大")
        }
        val nn = n.toInt()
        val kk = k.toInt()
        if (kk > nn) return BigInteger.ZERO
        val dp = Array(kk + 1) { BigInteger.ZERO }
        dp[0] = BigInteger.ONE
        for (i in 1..nn) {
            for (j in minOf(i, kk) downTo 1) {
                dp[j] = dp[j].multiply(BigInteger.valueOf(j.toLong())).add(dp[j - 1])
            }
            dp[0] = BigInteger.ZERO
        }
        return dp[kk]
    }

    private fun factorial(n: BigInteger): BigInteger {
        var out = BigInteger.ONE
        var i = BigInteger.valueOf(2)
        while (i <= n) {
            out = out.multiply(i)
            i = i.add(BigInteger.ONE)
        }
        return out
    }

    private fun binomial(n: BigInteger, k: BigInteger): BigInteger {
        if (k.signum() < 0 || k > n) return BigInteger.ZERO
        val nk = n.subtract(k)
        val kk = if (k > nk) nk else k
        var out = BigInteger.ONE
        var i = BigInteger.ONE
        while (i <= kk) {
            out = out.multiply(n.subtract(kk).add(i)).divide(i)
            i = i.add(BigInteger.ONE)
        }
        return out
    }

    // ------------------------------------------------------------------ 文本扫描

    private fun stripOuterParens(input: String): String {
        var t = input.trim()
        while (t.length >= 2 && t.first() == '(' && t.last() == ')') {
            val close = matchingClose(t, 0, '(', ')')
            if (close != t.length - 1) break
            t = t.substring(1, t.length - 1).trim()
        }
        return t
    }

    private fun stripBraces(raw: String): String? {
        val t = raw.trim()
        if (!t.startsWith("{") || !t.endsWith("}")) return null
        val close = matchingClose(t, 0, '{', '}')
        if (close != t.length - 1) return null
        return t.substring(1, t.length - 1)
    }

    private fun isListString(raw: String): Boolean = stripBraces(raw) != null

    private fun splitTopLevelList(raw: String): List<String> {
        val inner = stripBraces(raw) ?: return listOf(raw.trim())
        if (inner.isBlank()) return emptyList()
        return splitTopLevel(inner, ',').map { it.trim() }
    }

    private fun matchingClose(s: String, openIndex: Int, open: Char, close: Char): Int {
        var depth = 0
        var inQuote = false
        var i = openIndex
        while (i < s.length) {
            val c = s[i]
            if (c == '"') inQuote = !inQuote
            if (!inQuote) {
                if (c == open) depth++
                else if (c == close) {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun splitTopLevel(s: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        var depth = 0
        var inQuote = false
        var start = 0
        for (i in s.indices) {
            val c = s[i]
            if (c == '"') {
                inQuote = !inQuote
                continue
            }
            if (inQuote) continue
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> depth--
                delimiter -> if (depth == 0) {
                    out.add(s.substring(start, i))
                    start = i + 1
                }
            }
        }
        out.add(s.substring(start))
        return out
    }

    private fun splitTopLevelToken(s: String, token: String): Pair<String, String>? {
        var depth = 0
        var inQuote = false
        var i = 0
        while (i <= s.length - token.length) {
            val c = s[i]
            if (c == '"') {
                inQuote = !inQuote
                i++
                continue
            }
            if (!inQuote) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                }
                if (depth == 0 && s.startsWith(token, i)) {
                    // `<`/`>` 不能吃掉 `->` 的 `>`，也不能拆开 `<=`/`>=`/`==`/`!=`。
                    if (token == ">" && i > 0 && s[i - 1] == '-') {
                        i++
                        continue
                    }
                    if (token == "<" || token == ">") {
                        val next = s.getOrNull(i + 1)
                        val prev = s.getOrNull(i - 1)
                        if (next == '=') {
                            i++
                            continue
                        }
                        if (prev != null && (prev == '<' || prev == '>' || prev == '!' || prev == '=')) {
                            i++
                            continue
                        }
                    }
                    val left = s.substring(0, i)
                    val right = s.substring(i + token.length)
                    if (left.isNotBlank() && right.isNotBlank()) return left to right
                }
            }
            i++
        }
        return null
    }

    private data class AssignmentMatch(val lhs: String, val op: String, val rhs: String)

    private fun findTopLevelAssignment(s: String): Triple<String, String, String>? {
        var depth = 0
        var inQuote = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '"') {
                inQuote = !inQuote
                i++
                continue
            }
            if (!inQuote) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                }
                if (depth == 0) {
                    for (op in listOf("+=", "-=", "*=", "/=")) {
                        if (s.startsWith(op, i)) {
                            return Triple(s.substring(0, i), op, s.substring(i + op.length))
                        }
                    }
                    if (c == '=') {
                        val prev = s.getOrNull(i - 1)
                        val next = s.getOrNull(i + 1)
                        if (next == '=' || prev == '=' || prev == '<' || prev == '>' || prev == '!' ||
                            prev == ':' || next == '>'
                        ) {
                            i++
                            continue
                        }
                        if (prev == null || prev != ':') {
                            return Triple(s.substring(0, i), "=", s.substring(i + 1))
                        }
                    }
                }
            }
            i++
        }
        return null
    }

    private fun parseCall(raw: String): Pair<String, List<String>>? {
        val nameMatch = Regex("^[A-Za-z_$][A-Za-z0-9_$]*").find(raw) ?: return null
        val name = nameMatch.value
        var i = name.length
        while (i < raw.length && raw[i].isWhitespace()) i++
        if (i >= raw.length || raw[i] != '[') return null
        val close = matchingClose(raw, i, '[', ']')
        if (close < 0) return null
        // 调用之后只允许空白。
        if (raw.substring(close + 1).isNotBlank()) return null
        val inner = raw.substring(i + 1, close)
        if (inner.isBlank()) return name to emptyList()
        return name to splitTopLevel(inner, ',').map { it.trim() }
    }

    private fun substitute(raw: String, env: Map<String, String>): String {
        if (env.isEmpty()) return raw
        val keys = env.keys.filter { IDENT.matches(it) }.sortedByDescending { it.length }
        if (keys.isEmpty()) return raw
        val pattern = Regex(
            "(?<![A-Za-z0-9_$])(?:" + keys.joinToString("|") { Regex.escape(it) } +
                ")(?![A-Za-z0-9_$])",
        )
        return pattern.replace(raw) { m ->
            val v = env[m.value]?.trim().orEmpty()
            when {
                v.isEmpty() -> "0"
                v.startsWith("{") -> v
                v == "True" || v == "False" -> v
                else -> "($v)"
            }
        }
    }
}
