package com.nonvioce.cal.tools

import org.junit.Test
import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.form.tex.TeXFormFactory

class Batch14ProbeTest {
    @Test fun probeDump() {
        val sb = StringBuilder()
        fun line(s: String) { sb.append(s).append('\n') }
        val e = ExprEvaluator(false, 100.toShort())
        fun raw(expr: String) {
            val s = try { e.evaluate(expr).toString() } catch (t: Throwable) { "ERR:" + t }
            line("RAW|$expr => $s")
        }
        raw("Rationalize[With[{n=4,p=1/3}, n*p]]")
        raw("N[Round[Rationalize[With[{n=4,p=1/3}, n*p]], 1/10^10]]")
        raw("Rationalize[With[{n=4,p=1/3}, Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,4}]]]")
        raw("With[{n=4,p=1/3}, N[Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,4}], 10]]")
        raw("With[{nn=10,mm=4,kk=3}, N[Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/Binomial[nn,kk], {j, 0, 3}], 10]]")
        raw("N[Round[Rationalize[Total[{1/6, 1/6}]], 1/10^10]]")
        raw("N[Rationalize[Total[{1/3}]] , 10]")
        raw("N[Rationalize[Total[{1}]] , 10]")
        raw("TeXForm[1/3 + x^2]")
        raw("TeXForm[x^3 - x - 2]")
        raw("Rationalize[1/3]")
        val tf = TeXFormFactory()
        val parsed = e.evaluate("2/3 + Sqrt[2]")
        val tsb = StringBuilder(); tf.convert(tsb, parsed)
        line("TEXFACTORY|2/3+Sqrt[2] => $tsb")
        line("TEXFORM|1/3+2 => " + e.evaluate("TeXForm[1/3+2]"))

        fun dump(name: String, rows: List<ToolRow>) {
            line("== $name ==")
            for (r in rows) line("  ${r.label} | ${r.text} | tex=${r.tex?.take(80)}")
        }
        dump("01cuowei-1", computeCuoWeiRows(listOf("1","0","3","0"), 10))
        dump("01cuowei-2", computeCuoWeiRows(listOf("2","1","2","1"), 10))
        dump("02binom-1", computeBinomialRows(listOf("4","1/3"), 10).rows)
        dump("02binom-2", computeBinomialRows(listOf("5","1/2"), 10).rows)
        dump("03hyper-1", computeHypergeometricRows(listOf("10","4","3"), 10).rows)
        dump("03hyper-2", computeHypergeometricRows(listOf("8","3","2"), 10).rows)
        dump("04conv-1", computeConvolutionRows(listOf(ConvRow("0","1/2"),ConvRow("1","1/2")), listOf(ConvRow("0","1/3"),ConvRow("1","1/3"),ConvRow("2","1/3")), 10))
        dump("04conv-2", computeConvolutionRows(listOf(ConvRow("0","1/4"),ConvRow("1","1/2"),ConvRow("2","1/4")), listOf(ConvRow("0","1/2"),ConvRow("1","1/2")), 10))
        dump("05chi-1", computeChiSquareRows(listOf("10","20","30","40"), 10))
        dump("05chi-2", computeChiSquareRows(listOf("5","7","8","4"), 10))
        dump("06reg-1", computeRegressionRows(listOf("1 2 3","2 4 6"), 10))
        dump("06reg-2", computeRegressionRows(listOf("1 2 3 4","2 3 5 8"), 10))
        dump("07mix-1", computeMixedVarianceRows(listOf("2 3","1/2 3/2","1 1"), 10))
        dump("07mix-2", computeMixedVarianceRows(listOf("1 2","0 2","1 4"), 10))
        dump("08hist-1", computeHistogramRows(listOf("0","1","1/2 1/3 1/6",""), 10).rows)
        dump("08hist-2", computeHistogramRows(listOf("0","1","1/2 1/3 1/6","3/4"), 10).rows)
        val sc1 = computeStatisticalCharts("bar", listOf(listOf("A","0.5"), listOf("B","2")))
        line("== 09charts-1 == labels=${sc1.labels} values=${sc1.values}")
        val sc2 = computeStatisticalCharts("pie", listOf(listOf("A","10"), listOf("B","30")))
        line("== 09charts-2 == labels=${sc2.labels} values=${sc2.values} pct=${sc2.percentages}")
        dump("10group-1", computeGroupAllocationRows(listOf("5","3"), 10))
        dump("10group-2", computeGroupAllocationRows(listOf("4","2"), 10))
        dump("11cycle-1", computeCycleColoringRows(listOf("5","3"), 10))
        dump("11cycle-2", computeCycleColoringRows(listOf("4","2"), 10))
        dump("12sym-1m0", computeSymmetryRows(listOf("1","1","2","1","0"), 0, 10))
        dump("12sym-2m2", computeSymmetryRows(listOf("1","0","0","0","1","0"), 2, 10))
        dump("12sym-3m1", computeSymmetryRows(listOf("1","0","0","2","3"), 1, 10))
        dump("13circle-1", computeCircleEquationRows(listOf("0","0","2","0","0","2"), 10))
        dump("13circle-2", computeCircleEquationRows(listOf("1","0","0","1","-1","0"), 10))
        dump("14vec-1", computeVectorNormalRows(listOf("0","0","0","1","0","0","0","1","0")))
        dump("14vec-2", computeVectorNormalRows(listOf("0","0","0","2/3","0","0","0","1","0")))
        dump("15bis-1", computeBisectionRows(listOf("x^3 - x - 2","1","2","0.0001","100")))
        dump("15bis-2", computeBisectionRows(listOf("x^2 - 2","1","2","0.0001","100")))
        dump("16plot-1", functionPlotFailureRows(listOf("bad：x")))
        dump("16plot-2", functionPlotFailureRows(emptyList()))
        line("== 17param-1 == " + parametricEquationText("Cos[t]","Sin[t]","0","6.3","0.1", planParametricRequest("Cos[t]","Sin[t]","0","6.3","0.1").count))
        line("== 17param-2 == " + parametricEquationText("2*Cos[t]","Sin[t]","0","6.3","0.1", planParametricRequest("2*Cos[t]","Sin[t]","0","6.3","0.1").count))
        throw AssertionError("BATCH14PROBE-BEGIN\n$sb\nBATCH14PROBE-END")
    }
}
