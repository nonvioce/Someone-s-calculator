package com.nonvioce.cal.tools

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

/**
 * 批次 64：17 个工具改为 Kotlin 精确计算（有理数 + 简单根式）。
 *
 * 用户可见的公式表达式统一写 Giac 语法（小写函数名、圆括号、*、^）；
 * 这里只负责精确数值，不依赖 Mathematica/Symja 表达式。
 */
internal data class Rat private constructor(val n: BigInteger, val d: BigInteger) :
    Comparable<Rat> {

    val isZero: Boolean get() = n.signum() == 0
    val isInteger: Boolean get() = d == BigInteger.ONE

    fun toDouble(): Double {
        if (isZero) return 0.0
        if (isInteger) return n.toDouble()
        return n.toBigDecimal().divide(d.toBigDecimal(), MathContext(24)).toDouble()
    }

    fun approx(digits: Int): String = ExactApproxFormatter.decimal(toDouble(), digits)

    operator fun unaryMinus(): Rat = of(n.negate(), d)
    operator fun plus(other: Rat): Rat =
        of(n * other.d + other.n * d, d * other.d)
    operator fun minus(other: Rat): Rat =
        of(n * other.d - other.n * d, d * other.d)
    operator fun times(other: Rat): Rat =
        of(n * other.n, d * other.d)
    operator fun div(other: Rat): Rat {
        if (other.isZero) throw ArithmeticException("division by zero")
        return of(n * other.d, d * other.n)
    }
    operator fun times(other: Int): Rat = this * of(other.toLong())

    operator fun times(other: Long): Rat = this * of(other)
    operator fun plus(other: Int): Rat = this + of(other.toLong())
    operator fun div(other: Int): Rat = this / of(other.toLong())

    fun pow(exp: Int): Rat {
        if (exp == 0) return ONE
        if (exp < 0) return ONE / pow(-exp)
        return of(n.pow(exp), d.pow(exp))
    }

    fun abs(): Rat = if (n.signum() < 0) -this else this

    override fun compareTo(other: Rat): Int = (n * other.d).compareTo(other.n * d)

    override fun toString(): String = if (isInteger) n.toString() else "$n/$d"

    fun tex(): String = if (isInteger) {
        n.toString()
    } else if (n.signum() < 0) {
        "-\\frac{${n.negate()}}{$d}"
    } else {
        "\\frac{$n}{$d}"
    }

    companion object {
        val ZERO = Rat(BigInteger.ZERO, BigInteger.ONE)
        val ONE = Rat(BigInteger.ONE, BigInteger.ONE)

        fun of(n: Long): Rat = Rat(BigInteger.valueOf(n), BigInteger.ONE)

        fun of(n: Long, d: Long): Rat = of(BigInteger.valueOf(n), BigInteger.valueOf(d))

        fun of(n: BigInteger, d: BigInteger = BigInteger.ONE): Rat {
            if (d.signum() == 0) throw ArithmeticException("denominator is zero")
            var nn = n
            var dd = d
            if (dd.signum() < 0) {
                nn = nn.negate()
                dd = dd.negate()
            }
            if (nn.signum() == 0) return ZERO
            val g = nn.gcd(dd)
            return Rat(nn.divide(g), dd.divide(g))
        }

        fun parse(raw: String): Rat? {
            var t = raw.trim()
            if (t.isEmpty()) return null
            val slash = t.indexOf('/')
            if (slash > 0 && t.indexOf('/', slash + 1) < 0) {
                val left = parse(t.substring(0, slash)) ?: return null
                val right = parse(t.substring(slash + 1)) ?: return null
                if (right.isZero) return null
                return left / right
            }
            if (t.startsWith("+")) t = t.substring(1)
            return try {
                val dec = BigDecimal(t)
                val scale = dec.scale()
                if (scale <= 0) {
                    of(dec.unscaledValue().multiply(BigInteger.TEN.pow(-scale)))
                } else {
                    of(dec.unscaledValue(), BigInteger.TEN.pow(scale))
                }
            } catch (_: NumberFormatException) {
                null
            }
        }
    }
}

internal fun parseRatInput(raw: String, label: String): Rat =
    Rat.parse(raw) ?: throw ToolInputException("「$label」不是有效数字：$raw")

/**
 * 带简单根式的精确表达式：map[无平方因子 radicand (1 = 有理项)] -> 系数 Rat。
 * 覆盖三点法向量的 `sqrt(2)` 输入与圆的半径 `sqrt(2)` 输出。
 */
internal data class GExpr(private val terms: Map<BigInteger, Rat>) {

    fun isZero(): Boolean = terms.values.all { it.isZero }

    operator fun unaryMinus(): GExpr =
        GExpr(terms.mapValues { (_, v) -> -v }.filterValues { !it.isZero })

    operator fun plus(other: GExpr): GExpr {
        val out = HashMap<BigInteger, Rat>(terms)
        for ((k, v) in other.terms) {
            val sum = (out[k] ?: Rat.ZERO) + v
            if (sum.isZero) out.remove(k) else out[k] = sum
        }
        return GExpr(out)
    }

    operator fun minus(other: GExpr): GExpr = this + (-other)

    operator fun times(other: GExpr): GExpr {
        val out = HashMap<BigInteger, Rat>()
        for ((rk, rv) in terms) {
            for ((sk, sv) in other.terms) {
                if (rv.isZero || sv.isZero) continue
                val (sq, sf) = squareFree(rk.multiply(sk))
                val coeff = rv * sv * Rat.of(sq)
                val sum = (out[sf] ?: Rat.ZERO) + coeff
                if (sum.isZero) out.remove(sf) else out[sf] = sum
            }
        }
        return GExpr(out)
    }

    fun toDouble(): Double {
        var sum = 0.0
        for ((rad, coeff) in terms) {
            val root = if (rad == BigInteger.ONE) 1.0 else Math.sqrt(rad.toDouble())
            sum += coeff.toDouble() * root
        }
        return sum
    }

    fun approx(digits: Int): String = ExactApproxFormatter.decimal(toDouble(), digits)

    fun formatExact(): String {
        if (isZero()) return "0"
        val ordered = terms.entries.sortedWith(compareBy { it.key })
        val sb = StringBuilder()
        for ((idx, e) in ordered.withIndex()) {
            val rad = e.key
            val c = e.value
            val neg = c.n.signum() < 0
            val mag = c.abs()
            val body = if (rad == BigInteger.ONE) {
                mag.toString()
            } else {
                val root = "sqrt($rad)"
                if (mag == Rat.ONE) root else "${mag}*$root"
            }
            when {
                idx == 0 -> if (neg) sb.append('-') else Unit
                neg -> sb.append(" - ")
                else -> sb.append(" + ")
            }
            sb.append(body)
        }
        return sb.toString()
    }

    fun tex(): String {
        if (isZero()) return "0"
        val ordered = terms.entries.sortedWith(compareBy { it.key })
        val sb = StringBuilder()
        for ((idx, e) in ordered.withIndex()) {
            val rad = e.key
            val c = e.value
            val neg = c.n.signum() < 0
            val mag = c.abs()
            val body = if (rad == BigInteger.ONE) {
                mag.tex()
            } else {
                val root = "\\sqrt{$rad}"
                when {
                    mag == Rat.ONE -> root
                    mag.isInteger -> "${mag.n}$root"
                    else -> "\\frac{${mag.n}}{${mag.d}}$root"
                }
            }
            when {
                idx == 0 -> if (neg) sb.append('-') else Unit
                neg -> sb.append(" - ")
                else -> sb.append(" + ")
            }
            sb.append(body)
        }
        return sb.toString()
    }

    companion object {
        val ZERO = GExpr(emptyMap())

        fun of(r: Rat): GExpr = if (r.isZero) ZERO else GExpr(mapOf(BigInteger.ONE to r))
        fun of(v: Long): GExpr = of(Rat.of(v))
        fun of(n: Int): GExpr = of(Rat.of(n.toLong()))

        fun sqrtOf(r: Rat): GExpr {
            if (r == Rat.ZERO) return ZERO
            if (r.n.signum() < 0) throw ToolInputException("负数不能开平方")
            // sqrt(n/d) = sqrt(n*d)/d
            val (sq, sf) = squareFree(r.n.multiply(r.d))
            val coeff = Rat.of(sq, r.d)
            return GExpr(mapOf(sf to coeff))
        }

        fun parse(raw: String): GExpr? {
            val t = raw.trim()
            if (t.isEmpty()) return null
            Rat.parse(t)?.let { return of(it) }
            val sign = if (t.startsWith("-")) -1 else 1
            val body = when {
                t.startsWith("-") -> t.substring(1).trim()
                t.startsWith("+") -> t.substring(1).trim()
                else -> t
            }
            val m = Regex(
                "^(?:([0-9]+(?:\\.[0-9]+)?(?:/[0-9]+(?:\\.[0-9]+)?)?)\\s*\\*?\\s*)?" +
                    "(?:sqrt|Sqrt)\\s*[\\(\\[]\\s*([^\\)\\]]+)\\s*[\\)\\]]$",
            ).matchEntire(body) ?: return null
            val coeff = m.groupValues[1].takeIf { it.isNotEmpty() }?.let { Rat.parse(it) ?: return null }
                ?: Rat.ONE
            val inner = Rat.parse(m.groupValues[2].trim()) ?: return null
            var result = sqrtOf(inner) * of(coeff)
            if (sign < 0) result = -result
            return result
        }
    }
}

/** 整数平方根（Newton，避免依赖仅新 API 才有的 BigInteger.sqrt）。 */
private fun isqrt(n: BigInteger): BigInteger {
    if (n.signum() <= 0) return BigInteger.ZERO
    if (n <= BigInteger.ONE) return n
    var x = BigInteger.ONE.shiftLeft((n.bitLength() + 1) / 2)
    while (true) {
        val y = x.add(n.divide(x)).shiftRight(1)
        if (y >= x) return x
        x = y
    }
}

/** 返回 (s, r)：n = s^2 * r 且 r 无平方因子。 */
private fun squareFree(n0: BigInteger): Pair<BigInteger, BigInteger> {
    if (n0 <= BigInteger.ONE) return BigInteger.ONE to n0
    var n = n0
    var square = BigInteger.ONE
    var sf = BigInteger.ONE
    var p = 2L
    while (p <= 100_000L) {
        val bp = BigInteger.valueOf(p)
        if (bp.multiply(bp) > n) break
        var count = 0
        while (n.mod(bp).signum() == 0) {
            n = n.divide(bp)
            count++
        }
        if (count > 0) {
            if (count / 2 > 0) square = square.multiply(bp.pow(count / 2))
            if (count % 2 == 1) sf = sf.multiply(bp)
        }
        p = if (p == 2L) 3L else p + 2
    }
    if (n > BigInteger.ONE) {
        val root = isqrt(n)
        if (root.multiply(root) == n) square = square.multiply(root) else sf = sf.multiply(n)
    }
    return square to sf
}

/** 精确串（分数 / sqrt(...)）转 TeX；无法识别时原样返回。 */
internal fun exactTexOf(value: String): String {
    val t = value.trim()
    if (t.isEmpty()) return t
    Rat.parse(t)?.let { return it.tex() }
    GExpr.parse(t)?.let { return it.tex() }
    return t
}

/** 精确值 + 近似值两行（同值只留一行），用于工具页面。 */
internal fun exactApproxRows(
    label: String,
    exact: String,
    approx: String,
    tex: String? = exactTexOf(exact),
): List<ToolRow> {
    if (ExactApproxFormatter.sameValue(exact, approx)) {
        return listOf(ToolRow(label, exact, tex))
    }
    return listOf(
        ToolRow(label, exact, tex),
        ToolRow("$label（近似）", approx, approx),
    )
}
