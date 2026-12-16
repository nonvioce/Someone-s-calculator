import 'core_util.dart';

/// 2×2 列联表卡方检验的纯计算。
///
///   K² = n(ad − bc)² / ((a+b)(c+d)(a+c)(b+d))，n = a+b+c+d
class ChiSquareResult {
  const ChiSquareResult({required this.k2, required this.proportions});

  final double k2;

  /// [a/(a+b), b/(a+b), c/(c+d), d/(c+d)]，给堆积条形图。
  final List<double> proportions;

  Map<String, Object?> toJson() => <String, Object?>{
        'k2': k2,
        'proportions': proportions,
      };
}

ChiSquareResult computeChiSquare({
  required double a,
  required double b,
  required double c,
  required double d,
}) {
  for (final v in <double>[a, b, c, d]) {
    if (!v.isFinite) throw const ToolInputException('列联表计数必须是有限实数');
    if (v < 0) throw const ToolInputException('列联表计数不能为负数');
  }
  if (a + b == 0) throw const ToolInputException('第一行的计数不能全为 0（a+b = 0）');
  if (c + d == 0) throw const ToolInputException('第二行的计数不能全为 0（c+d = 0）');
  if (a + c == 0) throw const ToolInputException('第一列的计数不能全为 0（a+c = 0）');
  if (b + d == 0) throw const ToolInputException('第二列的计数不能全为 0（b+d = 0）');

  final n = a + b + c + d;
  final k2 = n * (a * d - b * c) * (a * d - b * c) /
      ((a + b) * (c + d) * (a + c) * (b + d));

  return ChiSquareResult(
    k2: k2,
    proportions: <double>[
      a / (a + b),
      b / (a + b),
      c / (c + d),
      d / (c + d),
    ],
  );
}
