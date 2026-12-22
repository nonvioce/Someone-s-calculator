package com.nonvioce.cal.tools

/**
 * 批次 56：218 函数在 SymEngine 下的可用性标注（盘点结果，不是门槛）。
 *
 * 清单由 `Batch56FunctionAvailabilityTest` 实测生成（218 中可算 60 / 不支持 158）；
 * 面板只做轻量灰字标注，控制台选中时给一行提示，均不删除条目。
 */
object FunctionAvailability {
    val unsupported: Set<String> = setOf(
        "ArcCot", "ArcSec", "ArcCsc", "ArcCoth", "ArcSech", "ArcCsch",
        "TrigExpand", "TrigReduce", "TrigToExp", "ExpToTrig", "Derivative", "Integrate",
        "Limit", "Sum", "Product", "Series", "DSolve", "Expand",
        "Factor", "FullSimplify", "Together", "Apart", "Cancel", "ExpandAll",
        "Collect", "Coefficient", "Numerator", "Denominator", "NSolve", "Reduce",
        "FindRoot", "Eliminate", "Roots", "Det", "Inverse", "Transpose",
        "Eigenvalues", "Eigenvectors", "MatrixPower", "MatrixRank", "Tr", "Norm",
        "IdentityMatrix", "DiagonalMatrix", "RowReduce", "Dot", "LinearSolve", "LeastSquares",
        "QRDecomposition", "LUDecomposition", "CholeskyDecomposition", "SingularValueDecomposition", "PolynomialQ", "PolynomialQuotient",
        "PolynomialRemainder", "PolynomialGCD", "PolynomialLCM", "CoefficientList", "Exponent", "Variables",
        "Prime", "PrimeQ", "NextPrime", "PrimePi", "FactorInteger", "GCD",
        "LCM", "Mod", "Divisors", "EulerPhi", "MoebiusMu", "DivisorSigma",
        "JacobiSymbol", "Multinomial", "Permutations", "Fibonacci", "LucasL", "BernoulliB",
        "StirlingS1", "CatalanNumber", "PartitionsP", "Beta", "BesselJ", "BesselY",
        "BesselI", "BesselK", "HermiteH", "LaguerreL", "LegendreP", "ChebyshevT",
        "ChebyshevU", "Zeta", "PolyGamma", "HarmonicNumber", "Median", "Variance",
        "StandardDeviation", "Covariance", "Correlation", "Quantile", "Quartiles", "Range",
        "Rest", "Most", "Take", "Drop", "Join", "Append",
        "Prepend", "Insert", "Delete", "Select", "Map", "Apply",
        "Reverse", "Partition", "Riffle", "Split", "Union", "Intersection",
        "Complement", "Xor", "Implies", "Equivalent", "Unequal", "Floor",
        "Ceiling", "RealDigits", "Precision", "Accuracy", "Chop", "Re",
        "Im", "Conjugate", "Arg", "ComplexExpand", "Random", "RandomInteger",
        "RandomReal", "RandomComplex", "SeedRandom", "RandomChoice", "RandomSample", "LaplaceTransform",
        "InverseLaplaceTransform", "ZTransform", "InverseZTransform", "Minimize", "Maximize", "FindMinimum",
        "FindMaximum", "NMinimize", "NMaximize", "Fit", "LinearModelFit", "FindFit",
        "Subsets", "MemberQ",
    )

    fun isUnsupported(name: String): Boolean = name in unsupported
}
