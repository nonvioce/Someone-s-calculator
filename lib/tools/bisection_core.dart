import 'core_util.dart';

/// 多项式求值（系数从常数项起：c0 + c1·x + c2·x² + …）。
/// 只用于 flutter-free 测试/golden 与原生侧同款 fixture，不依赖 Symja。
double evalPolynomial(List<double> coefficients, double x) {
  if (coefficients.isEmpty) {
    throw const ToolInputException('请至少填一个多项式系数');
  }
  var acc = 0.0;
  for (var i = coefficients.length - 1; i >= 0; i--) {
    acc = acc * x + coefficients[i];
  }
  return acc;
}

class BisectionRow {
  const BisectionRow({
    required this.iteration,
    required this.a,
    required this.b,
    required this.c,
    required this.fc,
  });

  final int iteration;
  final double a;
  final double b;
  final double c;
  final double fc;

  Map<String, Object?> toJson() => <String, Object?>{
        'iteration': iteration,
        'a': a,
        'b': b,
        'c': c,
        'fc': fc,
      };
}

class BisectionResult {
  const BisectionResult({
    required this.root,
    required this.iterations,
    required this.error,
    required this.rows,
  });

  final double root;
  final int iterations;
  final double error;
  final List<BisectionRow> rows;

  Map<String, Object?> toJson() => <String, Object?>{
        'root': root,
        'iterations': iterations,
        'error': error,
        'rows': <Object?>[for (final r in rows) r.toJson()],
      };
}

/// 二分法纯数值实现。
///
/// Widget 侧的符号表达式仍由 Symja 求值并保留精确语义；这里负责可复现的
/// 数值内核（golden / Kotlin 对齐）。
BisectionResult computeBisection({
  required double Function(double) f,
  required double a,
  required double b,
  required double tolerance,
  required int maxIterations,
}) {
  if (tolerance <= 0 || !tolerance.isFinite) {
    throw const ToolInputException('精度 tolerance 必须大于 0');
  }
  if (maxIterations <= 0) {
    throw const ToolInputException('最大迭代次数必须是正整数');
  }
  if (maxIterations > 100000) {
    throw const ToolInputException('最大迭代次数过大（上限 100000）');
  }
  if (!a.isFinite || !b.isFinite || a >= b) {
    throw const ToolInputException('区间左端点必须小于右端点');
  }

  final fa = f(a);
  final fb = f(b);
  if (!fa.isFinite || !fb.isFinite) {
    throw const ToolInputException('函数在区间端点处无定义或不是实数');
  }
  if (fa == 0) {
    return BisectionResult(
      root: a,
      iterations: 0,
      error: 0,
      rows: const <BisectionRow>[],
    );
  }
  if (fb == 0) {
    return BisectionResult(
      root: b,
      iterations: 0,
      error: 0,
      rows: const <BisectionRow>[],
    );
  }
  if ((fa > 0 && fb > 0) || (fa < 0 && fb < 0)) {
    throw const ToolInputException('函数在区间两端点必须异号');
  }

  var lo = a;
  var hi = b;
  var flo = fa;
  var c = lo + (hi - lo) / 2;
  var iterations = 0;
  final rows = <BisectionRow>[];

  while ((hi - lo).abs() > tolerance && iterations < maxIterations) {
    c = lo + (hi - lo) / 2;
    if (c == lo || c == hi) break;
    final fc = f(c);
    if (!fc.isFinite) {
      throw const ToolInputException('函数在区间端点处无定义或不是实数');
    }
    iterations++;
    rows.add(
      BisectionRow(
        iteration: iterations,
        a: lo,
        b: hi,
        c: c,
        fc: fc,
      ),
    );
    if (fc == 0) {
      lo = c;
      hi = c;
      break;
    }
    if ((flo < 0) != (fc < 0)) {
      hi = c;
    } else {
      lo = c;
      flo = fc;
    }
  }

  return BisectionResult(
    root: c,
    iterations: iterations,
    error: (hi - lo).abs(),
    rows: rows,
  );
}
