/// 数学排版核心 —— 输入行"像手写的样子"靠的就是这一层。
///
/// 思路直接借自 Planète Casio 的 TeX 引擎（Lephenixnoir/TeX）：那里的节点
/// `layout()` 只算三件事 —— width、height、line（顶部到基线）—— 父节点就靠
/// 这三个数摆放孩子，`render()` 拿到"左上角 + 基线"的绝对位置去画。本文件是
/// 同一套模型在 Flutter 里的对应物：**度量先行，摆放看度量**。
///
/// 为什么不用现成的 Row/Wrap：它们只会"垂直居中"或"顶端对齐"，而数学式子里
/// 唯一有意义的对齐是**基线对齐** —— ∫ 那个大字形的基线和后面 dx 的基线必须
/// 是同一条，居中就会上下错开。Row 的 `CrossAxisAlignment.baseline` 又要求每个
/// 孩子都能上报基线，而分数、根号这类复合结构根本没有"文字基线"可报，只能自己
/// 算出来。既然横竖都要自己算，那就干脆全套自己算。
///
/// 摆放的手法：每个孩子套一层 `Padding(top: 基线 - 孩子基线)`，再扔进
/// `Row(crossAxisAlignment: start)` —— 于是所有孩子的基线自然落在同一条水平线上。
/// 于是"盒子的实际尺寸"就等于算出来的度量，父节点的度量跟着成立，层层自洽。
/// 这样又能白拿 Flutter 的点击命中和绘制，不必自己写 RenderObject。
library;

import 'dart:math' as math;

import 'package:flutter/material.dart';

// ---------------------------------------------------------------------- 度量

/// 一个排版盒子的度量。
///
/// 坐标以**基线**为基准：ascent 是基线上方的高度，descent 是下方的高度。
/// `height = ascent + descent`。对应 TeX 引擎里的 `height` / `line` 两个字段
/// （它拆成"总高"和"基线上方高"，这里拆成上下两段，省一次减法）。
@immutable
class MathMetrics {
  const MathMetrics({
    required this.width,
    required this.ascent,
    required this.descent,
  });

  /// 纯空白格子（没有墨水，但占位）。
  const MathMetrics.space(this.width) : ascent = 0, descent = 0;

  final double width;
  final double ascent;
  final double descent;

  double get height => ascent + descent;

  @override
  String toString() =>
      'MathMetrics(${width.toStringAsFixed(1)} × '
      '${ascent.toStringAsFixed(1)}+${descent.toStringAsFixed(1)})';

  @override
  bool operator ==(Object other) =>
      other is MathMetrics &&
      other.width == width &&
      other.ascent == ascent &&
      other.descent == descent;

  @override
  int get hashCode => Object.hash(width, ascent, descent);
}

/// 一个排版好的盒子：度量 + 内容。
///
/// 约定（[flowOf] / [stackedOf] 都按这条保证）：**内容自身的尺寸就等于
/// [metrics]**。所以父级只管按度量摆放，不需要再去问孩子的实际尺寸。
class MathBox {
  const MathBox(this.metrics, this.child);

  final MathMetrics metrics;
  final Widget child;
}

// ---------------------------------------------------------------- 文字度量

/// 度量缓存。键是"文字 + 会影响尺寸的样式字段 + 缩放"，值直接复用。
///
/// 为什么必须量准：上标要抬多高、分式横线画在哪、光标竖多长，全是从这些数字
/// 推出来的。量出来的和真正渲染出来的差一个像素，上下就会错开一个像素。
///
/// 文字样式（[TextStyle]）没实现值相等，所以这里手工列出会改变尺寸的那些字段
/// 当键 —— 颜色、阴影之类不影响尺寸的字段刻意不进键，免得缓存白碎。
final _glyphCache = <_GlyphKey, MathMetrics>{};

/// 度量缓存的键。
///
/// [TextStyle] 没实现值相等，所以这里手工列出会改变尺寸的那些字段 ——
/// 颜色、阴影之类不影响尺寸的字段刻意不进键，免得缓存白碎。
/// [TextScaler] 本身实现了 `==`（线性缩放那几个实现），可以直接当键。
@immutable
class _GlyphKey {
  const _GlyphKey(this.text, this.style, this.scaler);

  final String text;
  final TextStyle style;
  final TextScaler scaler;

  @override
  bool operator ==(Object other) =>
      other is _GlyphKey &&
      other.text == text &&
      other.scaler == scaler &&
      other.style.fontFamily == style.fontFamily &&
      other.style.fontSize == style.fontSize &&
      other.style.fontStyle == style.fontStyle &&
      other.style.fontWeight == style.fontWeight &&
      other.style.letterSpacing == style.letterSpacing &&
      other.style.height == style.height;

  @override
  int get hashCode => Object.hash(
        text,
        scaler,
        style.fontFamily,
        style.fontSize,
        style.fontStyle,
        style.fontWeight,
        style.letterSpacing,
        style.height,
      );
}

/// 量一段文字。
///
/// [style] 必须是**合并之后**的最终样式（调用方负责把 [DefaultTextStyle]
/// 里的基础样式先合进来），[scaler] 也必须是真正渲染时会用的那个 ——
/// `Text` 会套 `MediaQuery.textScaler`，量的时候漏掉它，字号一放大就全错位。
MathMetrics measureGlyph(String text, TextStyle style, TextScaler scaler) {
  final key = _GlyphKey(text, style, scaler);

  final hit = _glyphCache[key];
  if (hit != null) return hit;

  // 缓存不设上限会随输入无限长（每个数字都是一条新文字）。表达式就那么长，
  // 真到上限说明键已经碎得没意义了，直接清空重来比做 LRU 简单。
  if (_glyphCache.length > 4096) _glyphCache.clear();

  final painter = TextPainter(
    text: TextSpan(text: text, style: style),
    textDirection: TextDirection.ltr,
    textScaler: scaler,
  )..layout();

  // 基线上方高度单独问 painter；行框总高减去它就是下方高度。
  final above = painter.computeDistanceToActualBaseline(TextBaseline.alphabetic);
  final m = MathMetrics(
    width: painter.width,
    ascent: above,
    descent: painter.height - above,
  );
  painter.dispose();

  _glyphCache[key] = m;
  return m;
}

// ------------------------------------------------------------ 原子与间距
//
// 一段数学式子里，"x"、"+"、"="、"," 两侧该留多少空是有定规的：运算符两边留
// 中等空隙、逗号后面留细空隙、括号内侧不留。TeX 把这套规矩写成一张
// 原子（atom）间距表，这里照抄一个简化版。
//
// 不这么做的话只能把字挨着排，"x+1" 会挤成 "x+1" 的样子 —— 手写时没人这么写。

/// 原子的类别。TeX 里叫 Ord / Op / Bin / Rel / Open / Close / Punct。
enum MathAtom {
  /// 普通项：数字、变量、函数名、整块结构。
  ord,

  /// 二元运算符：+ − × ÷。
  bin,

  /// 关系符：= == < > → 等。
  rel,

  /// 标点：逗号。
  punct,

  /// 左括号类。
  open,

  /// 右括号类。
  close,

  /// 大运算符（∫ ∑ ∏ lim）。间距上大致同 [ord]，但前面愿意留一点空。
  bigOp,
}

/// 间距表（单位：em）。
///
/// 数字对着 TeX 的 3mu / 4mu / 5mu（1mu = 1/18 em）取整：
///   细 3mu ≈ 0.167em，中 4mu ≈ 0.222em，粗 5mu ≈ 0.278em。
class MathSpace {
  const MathSpace._();

  /// 细空隙：逗号之后、函数名之前。
  static const thin = 0.167;

  /// 中等空隙：二元运算符两侧。
  static const medium = 0.222;

  /// 粗空隙：关系符两侧。
  static const thick = 0.278;

  /// 上下限离大运算符的竖直距离（TeX 的 `TEX_DISPLAY_SPACING` 放大一点）。
  static const limitGap = 0.18;

  /// 分数线上下留的空（TeX 的 `TEX_FRACTION_SPACING`）。
  static const fractionGap = 0.16;

  /// 大运算符中心高出基线多少（TeX/LaTeX 的"数学轴"轴高）。
  static const axis = 0.25;
}

/// 一个原子在给定上下文里"实际算哪一类"。
///
/// 二元运算符在一行的开头、或者跟在另一个二元运算符/关系符/左括号/逗号后面时，
/// 就是**正负号**（一元），间距按普通项算 —— 否则 "(-x)" 会排成 "(− x)"。
MathAtom effectiveAtom(MathAtom atom, MathAtom? previous) {
  if (atom != MathAtom.bin) return atom;
  if (previous == null) return MathAtom.ord;
  return switch (previous) {
    MathAtom.bin || MathAtom.rel || MathAtom.open || MathAtom.punct =>
      MathAtom.ord,
    _ => MathAtom.bin,
  };
}

/// 两个相邻原子之间该留的空隙（单位：em）。
double spaceBetween(MathAtom left, MathAtom right) {
  // 左括号右边、右括号左边、标点左边都不留空 —— "（ x" 和 "x ）" 都不是人写的。
  if (left == MathAtom.open || right == MathAtom.close) return 0;
  if (left == MathAtom.punct) return MathSpace.thin;

  return switch (left) {
    MathAtom.ord || MathAtom.bigOp => switch (right) {
        MathAtom.bin => MathSpace.medium,
        MathAtom.rel => MathSpace.thick,
        MathAtom.bigOp => MathSpace.thin,
        _ => 0,
      },
    MathAtom.bin => switch (right) {
        MathAtom.rel => 0, // "x = −1" 里的负号紧贴等号
        _ => MathSpace.medium,
      },
    MathAtom.rel => switch (right) {
        MathAtom.rel => 0,
        _ => MathSpace.thick,
      },
    MathAtom.close => switch (right) {
        MathAtom.bin => MathSpace.medium,
        MathAtom.rel => MathSpace.thick,
        _ => 0,
      },
    MathAtom.open || MathAtom.punct => 0,
  };
}

// ---------------------------------------------------------------- 水平流

/// 水平流里的一个孩子。
class FlowItem {
  const FlowItem(
    this.box, {
    this.atom = MathAtom.ord,
    this.raise = 0,
    this.spaceBefore = 0,
    this.spaceAfter = 0,
    this.key,
  });

  final MathBox box;

  /// 参与间距计算的类别。**null = 完全不参与** —— 光标这类装饰用它，
  /// 免得左右移动光标时旁边的空隙跟着跳。
  final MathAtom? atom;

  /// 相对公共基线抬高多少（上标靠它；对应 TeX 节点的 `l` 字段）。
  final double raise;

  /// 在间距表之外额外加的空隙（单位：em），比如函数名前面那个细空。
  final double spaceBefore;
  final double spaceAfter;

  /// 给测试用的定位锚（光标那根竖线就靠它）。
  final Key? key;
}

/// 第 [i] 个孩子左边该留的空隙（em）。
///
/// 间距只在**真实原子之间**算一次。光标这类"透明"孩子（atom 为 null）夹在中间时
/// 不吃也不挤掉它 —— 空隙落在这一段透明孩子的头上，于是光标在乘号左右挪动，
/// 乘号两边的空一分不变。
///
/// [atoms] 必须是**完整**的类别列表（整行都算完），否则"往右找最近的真实原子"
/// 会找不到 —— 这正是它不能在边算边填的那一轮里调用的原因。
double _gapAt(List<MathAtom?> atoms, int i) {
  if (i == 0) return 0;

  MathAtom? nearest(int from, int step) {
    for (var k = from; k >= 0 && k < atoms.length; k += step) {
      if (atoms[k] != null) return atoms[k];
    }
    return null;
  }

  if (atoms[i] != null) {
    // 自己就是真实原子：左邻也是真实原子时才轮到这里算空隙；
    // 左邻是透明的话，空隙已经在"那串透明的头一个"上留过了。
    if (atoms[i - 1] == null) return 0;
    return spaceBetween(atoms[i - 1]!, atoms[i]!);
  }

  // 自己是透明孩子：只有这一串透明的**头一个**才留空隙。
  if (atoms[i - 1] == null) return 0;
  final left = nearest(i - 1, -1);
  final right = nearest(i + 1, 1);
  if (left == null || right == null) return 0;
  return spaceBetween(left, right);
}

/// 把一个水平序列排成盒子：所有孩子压在**同一条基线**上，中间按原子间距表插空隙。
///
/// [em] 是当前字号，间距都按它折算（TeX 的 mu 也是这么定义的）。
MathBox flowOf(List<FlowItem> items, double em) {
  if (items.isEmpty) {
    return const MathBox(MathMetrics.space(0), SizedBox.shrink());
  }

  // 第一遍：定下每个孩子的实际类别，并算出公共基线。
  // 公共基线 = 所有孩子里最高的上升（含抬高量）；这正对应 TeX 引擎
  // `TeX_flow_layout()` 里的 above/below 归并。
  //
  // 类别必须一次算完再算空隙：空隙要"往右找最近的真实原子"，而那个原子
  // 可能还没轮到（光标本身也是透明的）。
  final atoms = <MathAtom?>[];
  var ascent = 0.0;
  var descent = 0.0;

  for (final it in items) {
    MathAtom? previous;
    for (var k = atoms.length - 1; k >= 0; k--) {
      if (atoms[k] != null) {
        previous = atoms[k];
        break;
      }
    }
    atoms.add(it.atom == null ? null : effectiveAtom(it.atom!, previous));
    ascent = math.max(ascent, it.box.metrics.ascent + it.raise);
    descent = math.max(descent, it.box.metrics.descent - it.raise);
  }

  // 第二遍：空隙 = 原子间距表 + 两侧各自的额外要求（函数名前的细空之类）。
  final gaps = <double>[];
  var width = 0.0;
  for (var i = 0; i < items.length; i++) {
    final gap = (i == 0 ? 0 : _gapAt(atoms, i) * em) +
        items[i].spaceBefore * em +
        (i == 0 ? 0 : items[i - 1].spaceAfter * em);
    gaps.add(gap);
    width += gap + items[i].box.metrics.width;
  }

  // 第二遍：基线定了，把孩子按 `top = 基线 - 自己的上升 - 抬高量` 顶下去。
  // 这个差理论上非负（基线取的就是最大值），但浮点减法可能给出 -1e-16 这种
  // 极小的负数，而 Padding 断言不接受负值 —— 夹一下。
  final children = <Widget>[];
  for (var i = 0; i < items.length; i++) {
    if (gaps[i] > 0) children.add(SizedBox(width: gaps[i]));
    final top = math.max(
      0.0,
      ascent - items[i].box.metrics.ascent - items[i].raise,
    );
    final child = Padding(
      padding: EdgeInsets.only(top: top),
      child: items[i].box.child,
    );
    children.add(
      items[i].key == null ? child : KeyedSubtree(key: items[i].key, child: child),
    );
  }

  return MathBox(
    MathMetrics(width: width, ascent: ascent, descent: descent),
    Row(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: children,
    ),
  );
}

/// 上下堆叠：把 [above] 与 [below] 竖着摞起来，横线/大运算符夹在中间。
///
/// 两种摆法，数学上各有各的规矩：
///
///  · [axisStackedOf]：中间那个符号的**中心压在数学轴**上（约 0.25em）。
///    大运算符走这条 —— Σ / ∫ 的中心和 `+`、`=` 的横向中线齐平，一行里才
///    看着是一条线上的东西（TeXbook 附录 G 的规矩）。
///
///  · [stackedOf]：中间（或上方最后一块）自己就落在基线上。lim 走这条 ——
///    "lim" 的基线就是这一段的基线，条件挂在它下面。
///
/// 两者都把每一层横向居中（对应 TeX 引擎 `chunk_layout_display()` 的
/// display 模式：上下标居中摆在底座的上下）。
MathBox _stack({
  required List<MathBox> above,
  required List<MathBox> below,
  required double ascent,
  required double descent,
  required double gap,
  required double em,
}) {
  final width = [...above, ...below]
      .fold<double>(0, (w, b) => math.max(w, b.metrics.width));

  final children = <Widget>[];
  for (var i = 0; i < above.length; i++) {
    if (i > 0) children.add(SizedBox(height: gap * em));
    children.add(above[i].child);
  }
  for (var i = 0; i < below.length; i++) {
    // 上下都不空时，中间那一道空隙只加一次 —— 上面那层已经垫过了。
    if ((i > 0 || above.isNotEmpty) && gap > 0) {
      children.add(SizedBox(height: gap * em));
    }
    children.add(below[i].child);
  }

  return MathBox(
    MathMetrics(width: width, ascent: ascent, descent: descent),
    SizedBox(
      width: width,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.center,
        children: children,
      ),
    ),
  );
}

/// 上下限分列两侧、中间那个符号压在数学轴上（Σ / ∏ / ∫ 用）。
///
/// [axis] 是轴高（相对字号）。中间符号的中心正好落在基线上方 axis 处，
/// 于是它和同一行里 `+`、`=` 的中线对齐。
MathBox axisStackedOf({
  MathBox? upper,
  MathBox? lower,
  required MathBox middle,
  required double em,
  double gap = MathSpace.limitGap,
  double axis = MathSpace.axis,
}) {
  final half = middle.metrics.height / 2;
  final axisEm = axis * em;

  var ascent = half + axisEm;
  var descent = half - axisEm;
  if (upper != null) ascent += upper.metrics.height + gap * em;
  if (lower != null) descent += lower.metrics.height + gap * em;

  return _stack(
    above: [?upper, middle],
    below: [?lower],
    ascent: ascent,
    descent: descent,
    gap: gap,
    em: em,
  );
}

/// 基线自己落在公共基线上的堆叠（lim 用）：[above] 最后一块的基线就是
/// 这一段的基线，[below] 挂在它下面。
MathBox stackedOf({
  List<MathBox> above = const [],
  List<MathBox> below = const [],
  required double em,
  double gap = 0,
}) {
  assert(above.isNotEmpty || below.isNotEmpty, '空的堆叠没有意义');

  var ascent = 0.0;
  for (var i = 0; i < above.length; i++) {
    if (i > 0) ascent += gap * em;
    ascent += above[i].metrics.height;
  }
  var descent = 0.0;
  for (var i = 0; i < below.length; i++) {
    if (i > 0 || above.isNotEmpty) descent += gap * em;
    descent += below[i].metrics.height;
  }

  return _stack(
    above: above,
    below: below,
    ascent: ascent,
    descent: descent,
    gap: gap,
    em: em,
  );
}

/// 横线（分数线）。宽度由调用方给定 —— 分式的度量里它是最宽的那个。
MathBox rule(double width, {required Color color, double thickness = 1.4}) =>
    MathBox(
      MathMetrics(width: width, ascent: thickness / 2, descent: thickness / 2),
      SizedBox(
        width: width,
        height: thickness,
        child: ColoredBox(color: color),
      ),
    );

/// 光标：一根竖线。上下高度自己撑满所在的那一行（[ascent] / [descent]）。
MathBox caretBox({
  required double ascent,
  required double descent,
  required double thickness,
  required double margin,
  required Color color,
}) =>
    MathBox(
      MathMetrics(
        width: thickness + margin * 2,
        ascent: ascent,
        descent: descent,
      ),
      Padding(
        padding: EdgeInsets.symmetric(horizontal: margin),
        child: SizedBox(
          width: thickness,
          height: ascent + descent,
          child: ColoredBox(color: color),
        ),
      ),
    );

/// 占位小方框：空槽没人往里填的时候给个"这儿能点"的暗示。
MathBox placeholderBox({
  required double ascent,
  required double descent,
  required double width,
  required Color color,
}) =>
    MathBox(
      MathMetrics(width: width, ascent: ascent, descent: descent),
      Container(
        width: width,
        height: ascent + descent,
        decoration: BoxDecoration(
          border: Border.all(color: color, width: 1),
          borderRadius: BorderRadius.circular(2),
        ),
      ),
    );

// -------------------------------------------------------------- 可变高度件

/// 根号：一条连起来的折线（下折 → 上挑 → 横线）盖住被开方数。
///
/// 用画笔画而不是"√ 字符 + 上边框"：后者两边各按各的字形对齐，中间必然断开。
/// 度量按内容算：宽度 = 折线臂 + 内容宽，基线上方 = 内容上方 + 横线占的那点。
MathBox radicalBox({
  required MathBox content,
  required double em,
  required Color color,
}) {
  final arm = em * 0.45; // 左侧"折"那一段的宽度
  final lift = em * 0.28; // 横线压在内容上方多少
  final w = content.metrics.width + arm;
  final top = content.metrics.ascent + lift;

  return MathBox(
    MathMetrics(
      width: w,
      ascent: top,
      descent: content.metrics.descent,
    ),
    CustomPaint(
      painter: RadicalPainter(color: color, arm: arm),
      child: Padding(
        padding: EdgeInsets.only(left: arm, top: lift),
        child: content.child,
      ),
    ),
  );
}

/// 根号折线的画笔。形状参数对着 TeX 引擎的 `sqrt_render()`：
/// 左下起笔 → 斜下折到底 → 挑到顶 → 横着盖住被开方数。
class RadicalPainter extends CustomPainter {
  const RadicalPainter({required this.color, required this.arm});

  final Color color;
  final double arm;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = color
      ..strokeWidth = 1.4
      ..style = PaintingStyle.stroke
      ..strokeJoin = StrokeJoin.miter
      ..strokeCap = StrokeCap.butt;

    final path = Path()
      ..moveTo(0, size.height * 0.55)
      ..lineTo(arm * 0.4, size.height * 0.92)
      ..lineTo(arm, 0)
      ..lineTo(size.width, 0);
    canvas.drawPath(path, paint);
  }

  @override
  bool shouldRepaint(covariant RadicalPainter old) =>
      old.color != color || old.arm != arm;
}

/// 会长的括号类：`( ) [ ] { } |`。
///
/// 平排的括号字符就那么高，套不住分数、Σ 这种高个子（LaTeX 里 `\left(` 就是干
/// 这个的）。这里按内容高度画出来：矮的时候直接用字形（字形比画的好看），
/// 高过一行才切换到画。
///
/// 内容高过这个倍数（相对一个 em）就换用画的括号。
const _stretchThreshold = 1.35;

/// 定界符的形状。每个形状都按"整高"绘制，长得像不像看 [DelimiterPainter]。
enum DelimKind { paren, bracket, brace, bar }

/// 从字形反查要画哪种形状。认不出来的一律按竖线（`|`）。
DelimKind delimKindOf(String glyph) => switch (glyph) {
      '(' || ')' => DelimKind.paren,
      '[' || ']' => DelimKind.bracket,
      '{' || '}' => DelimKind.brace,
      _ => DelimKind.bar,
    };

class DelimiterPainter extends CustomPainter {
  const DelimiterPainter({
    required this.kind,
    required this.opening,
    required this.color,
  });

  final DelimKind kind;
  final bool opening;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..color = color
      ..strokeWidth = 1.5
      ..style = PaintingStyle.stroke
      ..strokeCap = StrokeCap.butt;

    final w = size.width;
    final h = size.height;

    switch (kind) {
      case DelimKind.paren:
        // 上下各一段弧，中间鼓出去 —— 起止点在开口那一侧（左括号的起止点靠右）。
        final outer = opening ? w : 0.0; // 端点的 x
        final belly = opening ? 0.0 : w; // 中间鼓出去的 x
        canvas.drawPath(
          Path()
            ..moveTo(outer, 0)
            ..quadraticBezierTo(belly, 0, belly, h / 2)
            ..quadraticBezierTo(belly, h, outer, h),
          paint,
        );
      case DelimKind.bracket:
        final tip = opening ? w : 0.0;
        final back = opening ? 0.0 : w;
        canvas.drawPath(
          Path()
            ..moveTo(tip, 0)
            ..lineTo(back, 0)
            ..lineTo(back, h)
            ..lineTo(tip, h),
          paint,
        );
      case DelimKind.brace:
        // 上下两段弧 + 中间那个尖，尖落在中线上。
        final mid = h / 2;
        final tip = opening ? w : 0.0;
        final back = opening ? 0.0 : w;
        canvas.drawPath(
          Path()
            ..moveTo(tip, 0)
            ..quadraticBezierTo(back, 0, back, h * 0.22)
            ..lineTo(back, mid - h * 0.12)
            ..quadraticBezierTo(back, mid, tip, mid)
            ..quadraticBezierTo(back, mid, back, mid + h * 0.12)
            ..lineTo(back, h * 0.78)
            ..quadraticBezierTo(back, h, tip, h),
          paint,
        );
      case DelimKind.bar:
        canvas.drawLine(Offset(w / 2, 0), Offset(w / 2, h), paint);
    }
  }

  @override
  bool shouldRepaint(covariant DelimiterPainter old) =>
      old.kind != kind || old.opening != opening || old.color != color;
}

/// 需要拉伸吗？内容比一行文字高就得拉伸。
bool delimiterNeedsStretch(MathMetrics content, double em) =>
    content.height > em * _stretchThreshold;

/// 拉伸的定界符盒子：高度正好罩住 [content]。
MathBox stretchDelimiter({
  required MathMetrics content,
  required String glyph,
  required bool opening,
  required double em,
  required Color color,
}) {
  final kind = delimKindOf(glyph);
  final w = kind == DelimKind.bar ? em * 0.24 : em * 0.32;
  // 竖着的东西要越过上下边界一点点，才像"包住"而不是"夹住"。
  final over = em * 0.06;
  final ascent = content.ascent + over;
  final descent = content.descent + over;

  return MathBox(
    MathMetrics(width: w, ascent: ascent, descent: descent),
    SizedBox(
      width: w,
      height: ascent + descent,
      child: CustomPaint(
        painter: DelimiterPainter(kind: kind, opening: opening, color: color),
      ),
    ),
  );
}

/// 分式：分子 / 横线 / 分母，三段共用一条中线。
///
/// 关键在于**基线的位置**：分数横线要落在"数学轴"高度上（约 0.25em），
/// 也就是和 `+`、`=` 这些符号的横向中线齐平 —— 这正是手写和 LaTeX 的做法。
/// 直接把 Column 底对齐就错了：那样分母大一点分子就往上浮。
///
/// 横线宽度取分子分母里较宽的，两侧再各留一点 [margin]（LaTeX 的
/// `\frac` 横线比内容宽一点）。
MathBox fractionBox({
  required MathBox numerator,
  required MathBox denominator,
  required double em,
  required Color color,
  double gap = MathSpace.fractionGap,
  double margin = 0.1,
  double thickness = 1.4,
}) {
  final barWidth = math.max(numerator.metrics.width, denominator.metrics.width) +
      margin * 2 * em;

  // 横线中心到上方 / 下方各占多少。
  var ascent = numerator.metrics.height + gap * em + thickness / 2;
  var descent = denominator.metrics.height + gap * em + thickness / 2;

  // 把横线挪到数学轴上：轴在基线上方 axis*em 处。下降量不够就整体上抬。
  final axis = MathSpace.axis * em;
  final shift = math.min(axis, descent);
  ascent += shift;
  descent -= shift;

  return MathBox(
    MathMetrics(width: barWidth, ascent: ascent, descent: descent),
    SizedBox(
      width: barWidth,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.center,
        children: [
          numerator.child,
          SizedBox(height: gap * em),
          rule(barWidth, color: color, thickness: thickness).child,
          SizedBox(height: gap * em),
          denominator.child,
        ],
      ),
    ),
  );
}
