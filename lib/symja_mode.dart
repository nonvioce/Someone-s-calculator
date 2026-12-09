/// 「精确 / 近似」模式的纯逻辑 —— 不碰通道、不碰 Flutter，所以能直接单测。
///
/// 为什么单独一个文件：近似包装曾经是 `SymjaSession._applyMode` 里的一个私有方法，
/// 藏在通道调用中间，**没法单独测**。而它恰恰是「Expand 看起来没展开」的成因之一
/// （符号结果被 `N[Round[...]]` 包了一层），必须钉死边界：
/// 什么表达式该走近似、什么结果才允许被取近似。
library;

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
final RegExp _numericChars = RegExp(r'^[0-9+\-*/^.\s]+$');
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
    'N[Round[$resultText, 1/10^$digits]]';
