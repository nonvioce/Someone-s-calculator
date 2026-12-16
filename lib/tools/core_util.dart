/// 工具纯计算层的公共部分。
///
/// 这个文件**不 import Flutter**：golden 生成器（`parity/bin/generate_golden.dart`）
/// 直接用相对路径引用它，所以校验文案、数值格式必须保持纯 Dart 可运行。
library;

/// 输入不合法。文案直接显示给用户，也是 golden 里非法用例的断言内容。
class ToolInputException implements Exception {
  const ToolInputException(this.message);

  final String message;

  @override
  String toString() => message;
}

/// 统一容差：**绝对** 1e-9（不是相对容差）。
///
/// 频率之和、概率之和这类「理论上等于 1」的量用 1e-9：double 的机器精度约
/// 2.2e-16，经过一次求和/连乘后误差远小于 1e-9。输入 0.9999999（差 1e-7）会被
/// 拒绝，0.9999999999（差 1e-10）会被接受；Kotlin 的 TOOL_EPS 用同一个值、同为绝对容差。
const double toolEps = 1e-9;

final _fraction = RegExp(
  r'^([+-]?\d+(?:\.\d+)?)\s*/\s*([+-]?\d+(?:\.\d+)?)$',
);

double parseNumber(String raw, String label) {
  final t = raw.trim();
  if (t.isEmpty) throw ToolInputException('请填写「$label」');
  // 工具页的提示允许写 1/3；纯 Dart 侧也要支持，不能只有 Symja 能解析。
  final frac = _fraction.firstMatch(t);
  if (frac != null) {
    final numerator = double.parse(frac.group(1)!);
    final denominator = double.parse(frac.group(2)!);
    if (denominator == 0) {
      throw ToolInputException('「$label」的分母不能为 0：$t');
    }
    final v = numerator / denominator;
    if (!v.isFinite) {
      throw ToolInputException('「$label」不是有效数字：$t');
    }
    return v;
  }
  final v = double.tryParse(t);
  if (v == null || !v.isFinite) {
    throw ToolInputException('「$label」不是有效数字：$t');
  }
  return v;
}

/// 空格（或中英文逗号）分隔的数值列表。
List<double> parseNumberList(String raw, String label) {
  final t = raw.trim();
  if (t.isEmpty) throw ToolInputException('请填写「$label」');
  final parts = t.split(RegExp(r'[\s,，]+')).where((e) => e.isNotEmpty);
  final out = <double>[];
  for (final p in parts) {
    out.add(parseNumber(p, label));
  }
  if (out.isEmpty) throw ToolInputException('请填写「$label」');
  return out;
}

int parseInteger(String raw, String label) {
  final t = raw.trim();
  if (t.isEmpty) throw ToolInputException('请填写「$label」');
  final v = int.tryParse(t);
  if (v == null) throw ToolInputException('「$label」必须是整数，现在是「$t」');
  return v;
}

/// 显示用数值：12 位有效数字，去掉小数末尾的 0（科学计数法分支保留 12 位尾数）。
///
/// 只用于界面文字，不参与 golden 断言（golden 存 double，Kotlin 用 eps 比）。
/// Kotlin 的 `formatNumber` 与这里的阈值/位数逐项对齐：`|v|` 的十进制指数
/// < -6 或 >= 12 时用 `e±N` 指数形式，其余用普通小数。
String formatNumber(double v) {
  if (v == 0) return '0';
  if (v.isNaN) return 'NaN';
  if (v.isInfinite) return v > 0 ? 'Infinity' : '-Infinity';
  var s = v.toStringAsPrecision(12);
  if (!s.contains('e') && !s.contains('E') && s.contains('.')) {
    s = s.replaceFirst(RegExp(r'0+$'), '');
    if (s.endsWith('.')) s = s.substring(0, s.length - 1);
  }
  return s;
}
