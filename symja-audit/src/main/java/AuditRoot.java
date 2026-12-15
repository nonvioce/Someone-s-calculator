import org.matheclipse.core.basic.AndroidLoggerFix;
import org.matheclipse.core.eval.ExprEvaluator;
import org.matheclipse.core.form.tex.TeXFormFactory;
import org.matheclipse.core.interfaces.IAST;
import org.matheclipse.core.interfaces.IExpr;
import org.matheclipse.core.interfaces.INum;
import org.matheclipse.core.interfaces.ISymbol;

import java.util.concurrent.TimeUnit;

/**
 * App 侧 Symja 入口的可达性根（批次 17 体积裁剪用）。
 *
 * <p>symja-audit 的 ProGuard 输入只有依赖 jar，没有 App 的 Kotlin 类；如果不提供根，
 * 细粒度 keep 下所有 Symja 类都会被当不可达删掉。这里按 SymjaEngine / ExactApproxFormatter /
 * ToolPageLogic 实际调用的 API 反向引用一遍，让审计的收缩结果贴近 R8 的 App 构建。
 */
public final class AuditRoot {
    private AuditRoot() {}

    public static String run(String command) {
        AndroidLoggerFix.fix();
        ExprEvaluator evaluator = new ExprEvaluator(false, (short) 100);
        IExpr value = evaluator.evaluateWithTimeout(
                command, 15_000L, TimeUnit.MILLISECONDS, true, null);
        if (value == null) {
            return "";
        }
        if (value instanceof IAST) {
            IAST ast = (IAST) value;
            ast.head();
            ast.size();
            if (ast.size() > 1) ast.get(1);
            // SymjaEngine.graphicsToJson 直接 for-each 迭代 IAST。
            for (IExpr child : ast) {
                child.toString();
                if (child instanceof IAST) {
                    IAST nested = (IAST) child;
                    nested.head();
                    nested.size();
                }
            }
        }
        if (value instanceof INum) {
            ((INum) value).doubleValue();
        }
        if (value instanceof ISymbol) {
            ISymbol sym = (ISymbol) value;
            sym.clearValue();
        }
        // ExactApproxFormatter / SymjaEngine 对 IExpr 调 evalf()。
        IExpr evalf = value.evalf();
        if (evalf != null) evalf.toString();
        // SymjaEngine.clearAllAsync / variablesAsync / globalSymbols 访问符号表。
        for (java.util.Map.Entry<?, ?> entry
                : evaluator.getEvalEngine().getContext().entrySet()) {
            Object name = entry.getKey();
            Object rawSym = entry.getValue();
            if (name == null || !(rawSym instanceof ISymbol)) continue;
            ISymbol sym = (ISymbol) rawSym;
            if (name.toString().startsWith("$")) continue;
            if (sym.hasAssignedSymbolValue()) {
                IExpr assigned = sym.assignedValue();
                if (assigned != null) assigned.toString();
                sym.clearValue();
            }
        }
        StringBuilder sb = new StringBuilder();
        new TeXFormFactory().convert(sb, value);
        return sb.toString();
    }
}
