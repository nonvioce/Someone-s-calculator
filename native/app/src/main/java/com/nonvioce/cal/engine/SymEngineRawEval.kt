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

            else -> throw SymEngineException("暂不支持函数 $name")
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
