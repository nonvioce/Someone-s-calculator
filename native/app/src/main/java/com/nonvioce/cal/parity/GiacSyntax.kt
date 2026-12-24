package com.nonvioce.cal.parity

/**
 * 批次 60：Mathematica 风格（键面旧名字 / 旧存档）→ Giac 语法映射。
 *
 * Giac 约定（已对照 Giac 1.2.4-e6a23b0 源码与文档确认）：
 *  · 函数调用一律 `name(args)`；
 *  · `sin/cos/tan`、`asin/acos/atan`、`log`（自然对数）、`log10`、`logb(x,b)`、
 *    `exp`、`sqrt`、`abs`、`diff`、`integrate`、`limit`、`solve`、`laplace`、`evalf`；
 *  · 常量 `pi`、`e`（= exp(1)）、`i`（虚数单位，默认 i_sqrt_minus1=1）、`infinity`；
 *  · 向量/列表用 `[...]`，分号 `;` 分隔语句。
 */
private val GIAC_FUNCTION_NAMES: Map<String, String> = mapOf(
    // 三角 / 反三角 / 双曲
    "Sin" to "sin",
    "Cos" to "cos",
    "Tan" to "tan",
    "Cot" to "cot",
    "Sec" to "sec",
    "Csc" to "csc",
    "ArcSin" to "asin",
    "ArcCos" to "acos",
    "ArcTan" to "atan",
    "ArcCot" to "acot",
    "ArcSec" to "asec",
    "ArcCsc" to "acsc",
    "Sinh" to "sinh",
    "Cosh" to "cosh",
    "Tanh" to "tanh",
    "ArcSinh" to "asinh",
    "ArcCosh" to "acosh",
    "ArcTanh" to "atanh",
    "TrigExpand" to "trigexpand",
    "TrigToExp" to "trig2exp",
    "ExpToTrig" to "exp2trig",
    // 基本 / 对数 / 取整
    "Abs" to "abs",
    "Sign" to "sign",
    "Max" to "max",
    "Min" to "min",
    "Sqrt" to "sqrt",
    "Exp" to "exp",
    "Log" to "log",
    "Log10" to "log10",
    "Log2" to "log2",
    "Floor" to "floor",
    "Ceiling" to "ceil",
    "Round" to "round",
    "Gamma" to "Gamma",
    "Beta" to "Beta",
    "Erf" to "erf",
    "Erfc" to "erfc",
    "Factorial" to "factorial",
    "Binomial" to "binomial",
    "FactorialPower" to "perm",
    "Surd" to "surd",
    "HarmonicNumber" to "harmonic_sum",
    "Re" to "re",
    "Im" to "im",
    "Conjugate" to "conj",
    "Arg" to "arg",
    "N" to "evalf",
    // 微积分 / 方程
    "D" to "diff",
    "Derivative" to "diff",
    "Integrate" to "integrate",
    "Limit" to "limit",
    "Sum" to "sum",
    "Product" to "product",
    "Series" to "series",
    "DSolve" to "dsolve",
    "LaplaceTransform" to "laplace",
    "InverseLaplaceTransform" to "ilaplace",
    "Solve" to "solve",
    "NSolve" to "fsolve",
    "FindRoot" to "fsolve",
    // 代数
    "Expand" to "expand",
    "Factor" to "factor",
    "Simplify" to "simplify",
    "FullSimplify" to "simplify",
    "Together" to "normal",
    "Apart" to "partfrac",
    "Cancel" to "normal",
    "Collect" to "collect",
    "Numerator" to "numer",
    "Denominator" to "denom",
    "Resultant" to "resultant",
    "Coefficient" to "coeff",
    "CoefficientList" to "coeffs",
    // 线性代数
    "Det" to "det",
    "Inverse" to "inverse",
    "Transpose" to "transpose",
    "Eigenvalues" to "eigenvals",
    "Eigenvectors" to "eigenvectors",
    "MatrixPower" to "matpow",
    "MatrixRank" to "rank",
    "Tr" to "trace",
    "Norm" to "norm",
    "IdentityMatrix" to "identity",
    "DiagonalMatrix" to "diag",
    "RowReduce" to "rref",
    "Dot" to "dot",
    "Cross" to "cross",
    "LinearSolve" to "linsolve",
    // 数论 / 组合
    "Prime" to "ithprime",
    "PrimeQ" to "isprime",
    "NextPrime" to "nextprime",
    "FactorInteger" to "ifactor",
    "GCD" to "gcd",
    "LCM" to "lcm",
    "Mod" to "irem",
    "Divisors" to "idivis",
    "Permutations" to "permutations",
    "Mean" to "mean",
    "Median" to "median",
    "Variance" to "variance",
    "Covariance" to "covariance",
    "Correlation" to "correlation",
    "Quantile" to "quantile",
    // 列表
    "Length" to "size",
    "Sort" to "sort",
    "Reverse" to "revlist",
    "Join" to "concat",
    "Append" to "append",
    "Union" to "union",
    "Intersection" to "inter",
    "Difference" to "setdiff",
    "Subs" to "subst",
    "ReplaceAll" to "subst",
)

/** 把前端函数名统一成 Giac 名字；已是 Giac 小写名的原样返回。 */
fun giacFunctionName(name: String): String = GIAC_FUNCTION_NAMES[name] ?: name

/** 常量/布尔字面量映射（Serializer 与显示层共用）。 */
fun giacLiteralText(text: String): String = when (text) {
    "Pi" -> "pi"
    "E" -> "e"
    "I" -> "i"
    "Infinity" -> "infinity"
    "ComplexInfinity" -> "infinity"
    "True" -> "true"
    "False" -> "false"
    "Null" -> "Null"
    else -> text
}

/** 反向：Giac 结果文本里的名字用于旧逻辑判断时用（例如显示层）。 */
fun isGiacName(name: String): Boolean = giacFunctionName(name) == name.lowercase()
