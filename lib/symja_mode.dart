/// 「精确 / 近似」模式的纯逻辑 —— 不碰通道、不碰 Flutter，所以能直接单测。
///
/// 为什么单独一个文件：近似包装曾经是 `SymjaSession._applyMode` 里的一个私有方法，
/// 藏在通道调用中间，**没法单独测**。而它恰恰是「Expand 看起来没展开」的成因之一
/// （符号结果被 `N[Round[...]]` 包了一层），必须钉死边界：
/// 什么表达式该走近似、什么结果才允许被取近似。
library;

import 'console_commands.dart';
import 'symja_functions.dart';

/// 带赋值的表达式不参与近似。
///
/// `a = 1/3` 取近似就变成"先赋值再取近似"，显示和存储都可能走样；
/// `f[x_] := x^2` 更会被直接毁掉。
///
/// 前后都要看：旧实现是 `=(?!=)`，它只挡住了 `==` 的**第一个**等号，
/// 第二个等号照样匹配 —— 于是 `Solve[x^2-1==0, x]` 被误判成赋值，
/// 方程求解在近似模式下永远拿不到近似值。`(?<![=!])` 把 `==` 和 `!=` 都排掉。
final RegExp _assignment = RegExp(r'(?<![=!]):?=(?!=)');

/// 结果文本里只允许出现数字和小数点、算术符号 —— 出现任何字母就是符号结果。
///
/// 刻意**保守**：宁可少近似，也不要把符号结果改坏。所以
///   `0.5`、`-3`、`1/3`、`1.0*10^-20`  → 数值，可以取近似
///   `x^2+2*x+1`、`Sqrt[2]`、`{1,2}`、`Infinity`、`2*I` → 原样返回
/// （后两个含字母；花括号列表虽然元素都是数，但 Round 对列表的行为不值得赌。）
final RegExp _numericChars = RegExp(r'^[0-9eE+\-*/^().\s]+$');
final RegExp _hasDigit = RegExp(r'[0-9]');

/// 这条**用户表达式**该不该走"取近似"这条路。
///
/// [approximate] 是顶栏那个开关。返回 false 的两种情况：
/// 没开近似，或者表达式带赋值（见 [_assignment]）。
bool shouldApplyApproximation(String expr, {required bool approximate}) {
  if (!approximate) return false;
  if (expr.trim().isEmpty) return false;
  if (_assignment.hasMatch(expr)) return false;
  return true;
}

/// 求值结果是不是**纯数值** —— 只有纯数值才允许被取近似。
///
/// 符号结果（展开后的多项式、方程的解、矩阵……）必须原样返回，
/// 否则 `Expand[(x+1)^2]` 会先被 `Round` 拿去做数值运算，毁在原地。
bool isNumericResultText(String text) {
  final t = text.trim();
  if (t.isEmpty) return false;
  if (!_numericChars.hasMatch(t)) return false;
  return _hasDigit.hasMatch(t);
}

/// 把一个**已经算出来的数值结果**包成"保留 [digits] 位小数"的近似求值。
///
/// 包的是结果而不是用户表达式：用户表达式里可能有符号（`Sin[x]`），
/// 包在外面就是把符号运算整个毁掉。
///
/// 用 `Round` 而不是 `N[expr, k]`：Symja 的 N 忽略第二个参数。
String approximateResultExpr(String resultText, int digits) =>
    'evalf($resultText, $digits)';

// ------------------------------------------------------------------ 函数头大小写纠正

/// 控制台命令词（规范名 + 别名）：整行由 `_runCommand` 处理，不该被当成函数头去改写。
///
/// 为什么要在这里也挡一道：`plot`/`N`/`help` 这些命令行是按空格切参数的，
/// 不是 Symja 表达式，改写它们只会让人以为命令被改坏了。命令行走老路，一个字不动。
///
/// 命令名只在 `console_commands.dart` 定义一处，这里从那份清单派生命令词，
/// 不再各写一份字符串列表。用私有名，免得与导入的 `kConsoleCommands` 撞名。
final Set<String> _commandWords = <String>{
  for (final c in kConsoleCommands) c.name,
  for (final c in kConsoleCommands) ...c.aliases,
};

/// 函数头：一个标识符紧跟着 `[`。
///
/// 前面的 `(?<![A-Za-z0-9_])` 是必须的 —— 否则 `2expand[x]` 里的 `expand`
/// 也会被当成函数头，而它其实只是某个更长符号的一部分。
final RegExp _funcHead = RegExp(r'(?<![A-Za-z0-9_])([A-Za-z][A-Za-z0-9_]*)(?=\s*[\[(])');

/// 把小写/乱写的函数头改成 Symja 认的那个大小写。
///
/// 为什么需要：Symja 大小写敏感，`expand[...]` 里的 `expand` 是**未知符号**，
/// 会被原样吐回 —— 用户看到的是「这个函数根本没用」，而帮助页那句
/// 「命令全小写，大写的是 Symja 函数」正好把人往这个坑里带。
///
/// 规则（每一条都是为了不误伤）：
///  - 只看函数头（`name[`），变量名、常量、命令词一律不动；
///  - 大小写不敏感匹配 [known]，**唯一命中**才改；撞出多种写法就宁可不动；
///  - 长度 > 1 才改：`n`/`i`/`e`/`x` 这种单字母既可能是常量也可能是用户变量，
///    猜错比不改更糟；
///  - 已经是正确大小写的（`Expand[x]`）不动，也不出提示；
///  - 赋值号左边是**用户自己的定义**（`f[x_] := x^2`），不能动，只改等号右边。
///
/// 返回 `(改写后的表达式, 提示文本)`；没改写时提示为 null。
(String, String?) normalizeFunctionCase(
  String input, {
  List<String> known = kSymjaFunctions,
}) {
  if (input.trim().isEmpty) return (input, null);

  // 命令行整行不改写
  final firstWord = input.trim().split(RegExp(r'\s+')).first;
  if (_commandWords.contains(firstWord)) return (input, null);

  // 只从**最后一个**赋值号右边开始改：左边的 `f[x_]` 是用户自己的定义，
  // 改了就把人家的函数名毁了（一行里可能有多个定义，取最后一个最保守）。
  final assigns = _assignment.allMatches(input);
  final from = assigns.isEmpty ? 0 : assigns.last.end;

  // 小写 → 所有大小写写法；撞出多个就说明这个头不该猜
  final byLower = <String, List<String>>{};
  for (final k in known) {
    byLower.putIfAbsent(k.toLowerCase(), () => <String>[]).add(k);
  }

  final sb = StringBuffer();
  var last = 0;
  var changed = false;
  for (final m in _funcHead.allMatches(input)) {
    if (m.start < from) continue;
    final head = m.group(1)!;
    if (head.length <= 1) continue;
    final hits = byLower[head.toLowerCase()];
    if (hits == null || hits.length != 1) continue;
    final right = hits.single;
    if (right == head) continue;
    sb.write(input.substring(last, m.start));
    sb.write(right);
    last = m.start + head.length;
    changed = true;
  }
  if (!changed) return (input, null);

  sb.write(input.substring(last));
  final expr = sb.toString();
  return (expr, '（已按 Giac 语法改写为 $expr）');
}
