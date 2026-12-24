/// 把 Symja 的「规则列表」结果拆成书写习惯的解（`x_1 = -1`、`x_2 = 1`）。
///
/// 为什么单独一个文件、且不碰 Flutter：识别**只看形状**，不看用户敲了什么命令
/// —— Solve / NSolve / Roots / Reduce 都会吐出 `{{x->-1},{x->1}}` 这种东西。
/// 而认错的后果是把普通结果改坏（比如把矩阵 `{{1,2},{3,4}}` 当成解），
/// 所以解析必须是纯函数，边界能单测钉死。
///
/// 认不出来一律返回 null，调用方保持原样显示 —— 宁可少认，不可认错。
library;

/// 竖排列表里的一行：一组解。
class SolutionGroup {
  /// 这一行在结果里的序号，从 1 开始。
  final int index;

  /// 这一行里的赋值 `(变量名, 值)`，顺序保持内核给的顺序。
  ///
  /// 刻意用位置字段而不是具名字段：`(String var, String value)` 里的 `var`
  /// 是保留字，写不成具名字段。
  final List<(String, String)> assigns;

  const SolutionGroup(this.index, this.assigns);
}

/// 变量名：字母或 `$` 开头，后面跟字母数字下划线或 `$`（Symja 允许 `x$1`）。
///
/// 卡这么死是为了不误判 —— `2x->1`、`f[x]->1` 这种东西不可能是解的左边。
final RegExp _varName = RegExp(r'^[A-Za-z$][A-Za-z0-9_$]*$');

/// 渲染 TeX 时能直接当数学符号用的名字。
///
/// 带 `_` / `$` 的名字在 TeX 里会被当成下标 / 命令，直接塞进去会渲染错，
/// 所以这类名字整行退回纯文本（见 [solutionLineTex]）。
final RegExp _plainName = RegExp(r'^[A-Za-z][A-Za-z0-9]*$');

/// 文本是不是「解列表」。
///
/// 主路径（Giac，批次 76）：`list[x=1]`、`list[x=1,y=2]`、
/// `list[list[x=1,y=2],list[x=3,y=4]]`、`[[x=1],[x=3]]`、`list[]`、`x=1`。
/// 兜底（legacy Symja）：`x->-1`、`{x->-1}`、`{{x->-1},{x->1}}`、`{}`。
/// 认不出来返回 null，调用方保持原样显示。
List<SolutionGroup>? parseSolutionRules(String text) {
  final t = text.trim();
  if (t.isEmpty) return null;
  // 字符串字面量里可能有逗号和箭头，而解里不会有字符串 —— 拿不准就不认。
  if (t.contains('"')) return null;

  // 主路径（批次 76）：Giac 解写法 list[x=1] / list[list[x=1],...] / x=1。
  final giac = _parseGiacSolutionRules(t);
  if (giac != null) return giac;

  // 兜底：legacy Symja 规则列表 x->v / {{x->v},...}。
  if (!t.contains('->')) {
    // 没有箭头就只认「空解」这一个形状；`{{1,2},{3,4}}` 这种普通列表必须落回 null。
    final inner = _outerBraces(t);
    if (inner != null && inner.isEmpty) return const <SolutionGroup>[];
    return null;
  }

  // 最外层是花括号就剥掉；没包住整串（`{x->1},{y->2}`）就当没有。
  final inner = _outerBraces(t);
  final body = inner ?? t;
  if (inner == null && !_balanced(t)) return null;

  final items = _splitTopLevel(body);
  if (items == null || items.isEmpty) return null;

  final rows = <List<(String, String)>>[];
  final bare = <(String, String)>[];
  var sawGroup = false;
  for (final item in items) {
    if (item.isEmpty) return null; // `{x->1,}` 这种尾逗号不猜
    final wrapped = _outerBraces(item);
    if (wrapped != null) {
      // `{x->1,y->2}` —— 一个解（一组赋值）
      final rules = _parseRules(wrapped);
      if (rules == null) return null;
      rows.add(rules);
      sawGroup = true;
    } else {
      // `x->1` —— 一条规则。同一层的裸规则同属**一个**解：
      // `{x->1,y->2}` 是方程组的一个解，不是两个解。
      final rule = _parseRule(item);
      if (rule == null) return null;
      bare.add(rule);
    }
  }
  // 规则和组混着来（`{{x->1},y->2}`）形状说不清，不猜。
  if (sawGroup && bare.isNotEmpty) return null;
  if (bare.isNotEmpty) rows.add(bare);

  return <SolutionGroup>[
    for (var i = 0; i < rows.length; i++) SolutionGroup(i + 1, rows[i]),
  ];
}

/// 变量 → 它出现在多少组解里（同一组里重复只算一次）。
Map<String, int> solutionVariableCounts(List<SolutionGroup> groups) {
  final counts = <String, int>{};
  for (final g in groups) {
    final seen = <String>{};
    for (final a in g.assigns) {
      if (seen.add(a.$1)) counts[a.$1] = (counts[a.$1] ?? 0) + 1;
    }
  }
  return counts;
}

/// 第 [groupIndex]（0 起）行里 [variable] 的下标，从 1 开始。
///
/// 该变量总共只有一个解时返回 null —— 单解不编号，写 `x = -1` 而不是 `x_1 = -1`，
/// 这才是手写习惯（只有一个解时没人会写 `x_1`）。
int? solutionSubscript(
  List<SolutionGroup> groups,
  int groupIndex,
  String variable,
) {
  if ((solutionVariableCounts(groups)[variable] ?? 0) <= 1) return null;
  var n = 0;
  for (var i = 0; i <= groupIndex && i < groups.length; i++) {
    if (groups[i].assigns.any((a) => a.$1 == variable)) n++;
  }
  return n;
}

/// 一行解的 TeX，如 `x_{1}=-1`、方程组 `x_{1}=1,\;y_{1}=2`。
///
/// 值里有认不出的形状（或者变量名带 `_` / `$`）时返回 null，
/// 调用方退回纯文本那一行 —— 宁可一行朴素，也不要渲染出错的东西。
String? solutionLineTex(List<SolutionGroup> groups, int groupIndex) {
  if (groupIndex < 0 || groupIndex >= groups.length) return null;
  final parts = <String>[];
  for (final a in groups[groupIndex].assigns) {
    if (!_plainName.hasMatch(a.$1)) return null;
    final value = symjaValueToTex(a.$2);
    if (value == null) return null;
    final sub = solutionSubscript(groups, groupIndex, a.$1);
    parts.add(sub == null ? '${a.$1}=$value' : '${a.$1}_{$sub}=$value');
  }
  return parts.join(r',\;');
}

/// 一行解的纯文本（TeX 转不了时的退路），如 `x_1 = -1, y_1 = 2`。
String solutionPlainLine(List<SolutionGroup> groups, int groupIndex) {
  if (groupIndex < 0 || groupIndex >= groups.length) return '';
  final parts = <String>[];
  for (final a in groups[groupIndex].assigns) {
    final sub = solutionSubscript(groups, groupIndex, a.$1);
    parts.add(sub == null ? '${a.$1} = ${a.$2}' : '${a.$1}_$sub = ${a.$2}');
  }
  return parts.join(', ');
}

// ------------------------------------------------------------------ 解析

/// 整串被**同一对**花括号包住时返回里面的内容，否则 null。
///
/// `{x->1},{y->2}` 的首尾括号不是一对，所以返回 null —— 那种形状交给上层报错。
String? _outerBraces(String s) {
  if (!s.startsWith('{')) return null;
  var depth = 0;
  for (var i = 0; i < s.length; i++) {
    final c = s[i];
    if (c == '{' || c == '[' || c == '(') {
      depth++;
    } else if (c == '}' || c == ']' || c == ')') {
      depth--;
      if (depth < 0) return null;
      if (depth == 0 && i != s.length - 1) return null;
    }
  }
  if (depth != 0) return null;
  return s.substring(1, s.length - 1).trim();
}

/// 括号是否配平（不配平就不认，别去猜哪里少了括号）。
bool _balanced(String s) {
  var depth = 0;
  for (var i = 0; i < s.length; i++) {
    final c = s[i];
    if (c == '{' || c == '[' || c == '(') {
      depth++;
    } else if (c == '}' || c == ']' || c == ')') {
      depth--;
      if (depth < 0) return false;
    }
  }
  return depth == 0;
}

/// 按**顶层**逗号切开；括号里的逗号（`Root[f,1]`、`{1,2}`）不算。
List<String>? _splitTopLevel(String s) {
  final out = <String>[];
  var depth = 0;
  var start = 0;
  for (var i = 0; i < s.length; i++) {
    final c = s[i];
    if (c == '{' || c == '[' || c == '(') {
      depth++;
    } else if (c == '}' || c == ']' || c == ')') {
      depth--;
      if (depth < 0) return null;
    } else if (c == ',' && depth == 0) {
      out.add(s.substring(start, i).trim());
      start = i + 1;
    }
  }
  if (depth != 0) return null;
  out.add(s.substring(start).trim());
  return out;
}

// ------------------------------------------------------------------ Giac 解结构

/// 剥掉 Giac `list[...]` / `[...]` 最外层列表括号；不是完整单列表返回 null。
String? _giacListBody(String text) {
  final int start;
  if (text.startsWith('list[')) {
    start = 4;
  } else if (text.startsWith('[')) {
    start = 0;
  } else {
    return null;
  }
  if (!text.endsWith(']')) return null;
  var depth = 0;
  for (var i = start; i < text.length; i++) {
    final c = text[i];
    if (c == '[' || c == '(' || c == '{') {
      depth++;
    } else if (c == ']' || c == ')' || c == '}') {
      depth--;
      if (depth == 0) {
        if (i != text.length - 1) return null;
        return text.substring(start + 1, text.length - 1);
      }
    }
  }
  return null;
}

bool _hasTopLevelEq(String text) {
  var depth = 0;
  for (var i = 0; i < text.length; i++) {
    final c = text[i];
    if (c == '[' || c == '(' || c == '{') {
      depth++;
    } else if (c == ']' || c == ')' || c == '}') {
      depth--;
    } else if (c == '=' && depth == 0) {
      final prevOk = i == 0 || !'=:!<>'.contains(text[i - 1]);
      final nextNe = i + 1 >= text.length || text[i + 1] != '=';
      if (prevOk && nextNe) return true;
    }
  }
  return false;
}

/// 解析 Giac 赋值解 `x=1`（右侧允许表达式）；失败返回 null。
(String, String)? _parseGiacAssignment(String item) {
  final t = item.trim();
  if (t.isEmpty) return null;
  var depth = 0;
  var eq = -1;
  for (var i = 0; i < t.length; i++) {
    final c = t[i];
    if (c == '[' || c == '(' || c == '{') {
      depth++;
    } else if (c == ']' || c == ')' || c == '}') {
      depth--;
    } else if (c == '=' && depth == 0) {
      final prevOk = i == 0 || !'=:!<>'.contains(t[i - 1]);
      final nextNe = i + 1 >= t.length || t[i + 1] != '=';
      if (prevOk && nextNe) {
        if (eq >= 0) return null;
        eq = i;
      }
    }
  }
  if (eq <= 0 || eq >= t.length - 1) return null;
  final name = t.substring(0, eq).trim();
  final value = t.substring(eq + 1).trim();
  if (!_varName.hasMatch(name) || value.isEmpty) return null;
  if (!_balanced(value)) return null;
  if (_hasTopLevelEq(value)) return null;
  return (name, value);
}

List<(String, String)>? _parseGiacAssignments(String body) {
  if (body.trim().isEmpty) return null;
  final items = _splitTopLevel(body);
  if (items == null || items.isEmpty) return null;
  if (items.any((item) => item.isEmpty)) return null;
  final out = <(String, String)>[];
  for (final item in items) {
    final rule = _parseGiacAssignment(item);
    if (rule == null) return null;
    out.add(rule);
  }
  return out;
}

/// Giac 解形状：`list[x=1]` / `x=1` → 单组；`list[x=1,y=2]` → 单组两赋值；
/// `list[list[x=1,y=2],list[x=3,y=4]]` / `[[x=1],[x=3]]` → 多组；`list[]` → 空。
/// 不是赋值解（如 `list[-1,1]`、矩阵 `[[1,2],[3,4]]`）返回 null。
List<SolutionGroup>? _parseGiacSolutionRules(String text) {
  final t = text.trim();
  if (t.isEmpty) return null;
  final listBody = _giacListBody(t);
  if (listBody != null) {
    final body = listBody.trim();
    if (body.isEmpty) return const <SolutionGroup>[];
    final items = _splitTopLevel(body);
    if (items == null || items.isEmpty || items.any((it) => it.isEmpty)) {
      return null;
    }
    final nested = items.map((it) => _giacListBody(it.trim())).toList();
    if (nested.every((it) => it != null)) {
      final rows = <List<(String, String)>>[];
      for (final inner in nested) {
        final assigns = _parseGiacAssignments(inner!);
        if (assigns == null) return null;
        rows.add(assigns);
      }
      return <SolutionGroup>[
        for (var i = 0; i < rows.length; i++) SolutionGroup(i + 1, rows[i]),
      ];
    }
    if (nested.any((it) => it != null)) return null;
    final assigns = _parseGiacAssignments(body);
    if (assigns == null) return null;
    return <SolutionGroup>[SolutionGroup(1, assigns)];
  }
  final bare = _parseGiacAssignment(t);
  if (bare == null) return null;
  return <SolutionGroup>[SolutionGroup(1, <(String, String)>[bare])];
}

/// 顶层 `->` 的位置；没有就 -1。
int _indexOfTopLevelArrow(String s) {
  var depth = 0;
  for (var i = 0; i + 1 < s.length; i++) {
    final c = s[i];
    if (c == '{' || c == '[' || c == '(') {
      depth++;
    } else if (c == '}' || c == ']' || c == ')') {
      depth--;
    } else if (depth == 0 && c == '-' && s[i + 1] == '>') {
      return i;
    }
  }
  return -1;
}

/// 一串逗号分隔的规则（`x->1,y->2`）；任何一条认不出来就整体 null。
List<(String, String)>? _parseRules(String s) {
  final items = _splitTopLevel(s);
  if (items == null || items.isEmpty) return null;
  final out = <(String, String)>[];
  for (final item in items) {
    final rule = _parseRule(item);
    if (rule == null) return null;
    out.add(rule);
  }
  return out;
}

/// 一条规则 `变量 -> 值`；认不出来返回 null。
(String, String)? _parseRule(String s) {
  final t = s.trim();
  if (t.isEmpty) return null;
  final at = _indexOfTopLevelArrow(t);
  if (at < 0) return null;
  final name = t.substring(0, at).trim();
  final value = t.substring(at + 2).trim();
  if (!_varName.hasMatch(name)) return null;
  if (value.isEmpty) return null;
  // 值里再出现顶层箭头（`a->b->c`）说明这不是一条规则，别硬拆。
  if (_indexOfTopLevelArrow(value) >= 0) return null;
  if (!_balanced(value)) return null;
  return (name, value);
}

// ------------------------------------------------------------------ 值 → TeX

/// 把解的右值（Symja 文本）转成能喂给 `Math.tex` 的 TeX。
///
/// 刻意只认一个**保守的子集**：数字、标识符、`+ - * / ^`、括号，
/// 以及函数调用 `Name[...]` / `Name(...)`（Symja 的 `toString()` 两种都会打）。
/// 认不出来返回 null，让调用方整行退回纯文本 —— 渲染出错的东西比朴素更难发现。
String? symjaValueToTex(String value) => _TexWriter(value).parse();

class _TexWriter {
  final String src;
  int i = 0;

  _TexWriter(this.src);

  static bool _isWs(String c) =>
      c == ' ' || c == '\t' || c == '\n' || c == '\r';

  static bool _isDigit(String c) {
    final u = c.codeUnitAt(0);
    return u >= 0x30 && u <= 0x39;
  }

  static bool _isLetter(String c) {
    final u = c.codeUnitAt(0);
    return (u >= 0x41 && u <= 0x5A) || (u >= 0x61 && u <= 0x7A);
  }

  void _ws() {
    while (i < src.length && _isWs(src[i])) {
      i++;
    }
  }

  String? parse() {
    final out = _expr();
    if (out == null) return null;
    _ws();
    if (i < src.length) return null; // 尾巴上有多余的东西，认不出来
    return out;
  }

  String? _expr() {
    var left = _term();
    if (left == null) return null;
    while (true) {
      _ws();
      if (i >= src.length) break;
      final c = src[i];
      if (c != '+' && c != '-') break;
      i++;
      final right = _term();
      if (right == null) return null;
      left = '$left$c$right';
    }
    return left;
  }

  String? _term() {
    final parts = <String>[];
    final ops = <String>[];
    final first = _factor();
    if (first == null) return null;
    parts.add(first);
    while (true) {
      _ws();
      if (i >= src.length) break;
      final c = src[i];
      if (c != '*' && c != '/') break;
      i++;
      final f = _factor();
      if (f == null) return null;
      ops.add(c);
      parts.add(f);
    }
    if (!ops.contains('/')) {
      return parts.length == 1 ? parts.first : parts.join(r' \cdot ');
    }
    // 有除法就左结合折成 \frac；最前面那个负号提到整条分式外面，
    // 这样 `-1/2` 是 -\frac{1}{2} 而不是 \frac{-1}{2}。
    var sign = '';
    var acc = parts.first;
    if (acc.startsWith('-')) {
      sign = '-';
      acc = acc.substring(1);
    }
    for (var k = 0; k < ops.length; k++) {
      if (ops[k] == '/') {
        acc = '\\frac{$acc}{${parts[k + 1]}}';
      } else {
        acc = '$acc \\cdot ${parts[k + 1]}';
      }
    }
    return '$sign$acc';
  }

  String? _factor() {
    _ws();
    if (i < src.length && src[i] == '-') {
      i++;
      final f = _factor();
      return f == null ? null : '-$f';
    }
    if (i < src.length && src[i] == '+') {
      i++;
      return _factor();
    }
    var base = _atom();
    if (base == null) return null;
    _ws();
    if (i < src.length && src[i] == '^') {
      i++;
      final e = _factor();
      if (e == null) return null;
      base = '$base^{$e}';
    }
    return base;
  }

  String? _atom() {
    _ws();
    if (i >= src.length) return null;
    final c = src[i];

    if (c == '(' || c == '{') {
      final close = _matching(c, c == '(' ? ')' : '}');
      if (close < 0) return null;
      final inner = _TexWriter(src.substring(i + 1, close)).parse();
      if (inner == null) return null;
      i = close + 1;
      // 花括号在 Symja 里是列表，在 TeX 里是分组 —— 得转义。
      return c == '(' ? '($inner)' : '\\{$inner\\}';
    }

    if (_isDigit(c)) {
      final start = i;
      while (i < src.length && (_isDigit(src[i]) || src[i] == '.')) {
        i++;
      }
      return src.substring(start, i);
    }

    if (_isLetter(c)) {
      final start = i;
      while (i < src.length &&
          (_isLetter(src[i]) || _isDigit(src[i]) || src[i] == '_')) {
        i++;
      }
      final name = src.substring(start, i);
      // 带下划线的名字（`x_`）在 TeX 里会变成下标，认不出来就不转。
      if (name.contains('_')) return null;
      _ws();
      // 函数调用：Symja 的 `toString()` 对普通函数打方括号（`Root[f,1]`），
      // 对 Sqrt 这类会打圆括号（`Sqrt((4*2^(1/3))/(27+I*Sqrt(3)))`）。
      // 只有**紧跟标识符**的括号才是调用 —— `2*(x+1)` 里 `*` 之后是乘法分组，
      // 走的是本方法开头的 `(` 分支，不会误判。
      if (i < src.length && (src[i] == '[' || src[i] == '(')) {
        final open = src[i];
        final left = open == '[' ? r'\left[' : r'\left(';
        final right = open == '[' ? r'\right]' : r'\right)';
        final close = _matching(open, open == '[' ? ']' : ')');
        if (close < 0) return null;
        final args = _splitTopLevel(src.substring(i + 1, close));
        if (args == null) return null;
        if (args.length == 1 && args.first.isEmpty) return null;
        i = close + 1;
        final texArgs = <String>[];
        for (final a in args) {
          final t = _TexWriter(a).parse();
          if (t == null) return null;
          texArgs.add(t);
        }
        if (name == 'Sqrt' && texArgs.length == 1) {
          return '\\sqrt{${texArgs.first}}';
        }
        // 括号按来源原样保留：方括号调用渲染方括号，圆括号调用渲染圆括号。
        return '\\mathrm{$name}$left${texArgs.join(', ')}$right';
      }
      return _symbol(name);
    }

    return null;
  }

  /// 常量换成 TeX 里的写法；其余标识符原样（数学模式里自动斜体）。
  ///
  /// `I` / `E` 是 Symja 打出来的虚数单位与自然常数，按国标排成正体 `\mathrm{i}`/`\mathrm{e}`。
  String? _symbol(String name) => switch (name) {
        'Pi' => r'\pi',
        'Infinity' => r'\infty',
        'I' => r'\mathrm{i}',
        'E' => r'\mathrm{e}',
        _ => name,
      };

  /// 从当前位置起，找到与 [open] 配对的 [close] 的下标；没有就 -1。
  int _matching(String open, String close) {
    var depth = 0;
    for (var k = i; k < src.length; k++) {
      final c = src[k];
      if (c == open) {
        depth++;
      } else if (c == close) {
        depth--;
        if (depth == 0) return k;
      }
    }
    return -1;
  }
}
