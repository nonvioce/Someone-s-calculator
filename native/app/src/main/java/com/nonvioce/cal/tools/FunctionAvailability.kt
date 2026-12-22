package com.nonvioce.cal.tools

/**
 * 批次 56/57：218 函数在 SymEngine 下的可用性标注（盘点结果，不是门槛）。
 *
 * 清单由 `Batch56FunctionAvailabilityTest` 实测生成（批次 57 后 218 中可算 163 / 不支持 55）；
 * 面板只做轻量灰字标注，控制台选中时给一行提示，均不删除条目。
 */
object FunctionAvailability {
    val unsupported: Set<String> = setOf(
        "TrigExpand", "TrigReduce", "TrigToExp", "ExpToTrig", "Derivative", "Integrate",
        "Limit", "DSolve", "Expand", "Factor", "Together", "Apart", "Cancel", "ExpandAll",
        "Collect", "Coefficient", "Reduce", "Eliminate", "LeastSquares", "QRDecomposition",
        "LUDecomposition", "CholeskyDecomposition", "SingularValueDecomposition", "PolynomialQ",
        "PolynomialQuotient", "PolynomialRemainder", "PolynomialGCD", "PolynomialLCM",
        "CoefficientList", "Exponent", "Variables", "BesselJ", "BesselY", "BesselI",
        "BesselK", "Random", "RandomInteger", "RandomReal", "RandomComplex", "SeedRandom",
        "RandomChoice", "RandomSample", "LaplaceTransform", "InverseLaplaceTransform",
        "ZTransform", "InverseZTransform", "Minimize", "Maximize", "FindMinimum",
        "FindMaximum", "NMinimize", "NMaximize", "Fit", "LinearModelFit", "FindFit",
    )

    fun isUnsupported(name: String): Boolean = name in unsupported
}
