import 'dart:math' as math;

import 'package:flutter/material.dart';

import 'expr_node.dart';
import 'math_layout.dart';

/// 结构化表达式的 2D 编辑器视图。
///
/// 渲染分两层：
///   · [math_layout] 负责"量"和"摆" —— 每个结构先算出 width/ascent/descent，
///     再按**基线对齐**摆开（思路取自 Planète Casio 的 TeX 引擎）。
///   · 本文件负责"长什么样" —— 每种节点怎么变成盒子，以及点击命中、光标、
///     选区这些交互。
///
/// 为什么不再直接用 Column/Row + 居中：那样分数、Σ、根号各自按自己的盒子居中，
/// 于是 `∫` 的基线和后面 `dx` 的基线对不上，一行里就开始错位。基线对齐才是
/// 数学排版里唯一说得通的对齐方式。
class ExprEditor extends StatelessWidget {
  const ExprEditor({
    super.key,
    required this.doc,
    required this.onChanged,
    required this.onCaretTapped,
    this.fontSize = 22,
  });

  final ExprDoc doc;

  /// 光标或内容变化后调用，让页面刷新。
  final VoidCallback onChanged;

  /// 用户点了**光标已经所在的那个位置**（且没有选区）—— 页面据此弹出"粘贴"。
  final VoidCallback onCaretTapped;

  final double fontSize;

  /// 点一个节点。
  ///
  /// 三种语义：
  ///  · 有选区时 → 扩展选区（"按住选中一个，再点另一个"）
  ///  · 没选区、但点的是光标已经待着的地方 → 交给页面弹粘贴
  ///  · 其余 → 移动光标
  void _tapNode(SlotPath parent, int index, bool before) {
    if (doc.selection != null) {
      doc.extendSelectionTo(parent, index);
      onChanged();
      return;
    }
    final target = SlotPath(parent.steps, before ? index : index + 1);
    if (doc.cursor == target) {
      onCaretTapped();
      return;
    }
    doc.cursor = target;
    onChanged();
  }

  /// 长按一个节点 → 选中它，工具条随之出现。
  void _longPressNode(SlotPath parent, int index) {
    doc.selectNodeAt(parent, index);
    onChanged();
  }

  /// 点槽的空白处：有选区就取消选区，否则光标落到槽尾。
  void _tapSlot(SlotPath path, SeqNode seq) {
    if (doc.selection != null) {
      doc.clearSelection();
      onChanged();
      return;
    }
    final p = SlotPath(path.steps, seq.children.length);
    if (doc.cursor == p) {
      onCaretTapped();
      return;
    }
    doc.cursor = p;
    onChanged();
  }

  @override
  Widget build(BuildContext context) {
    final renderer = _Renderer(
      doc: doc,
      scaler: MediaQuery.textScalerOf(context),
      base: DefaultTextStyle.of(context).style,
      scheme: Theme.of(context).colorScheme,
      baseSize: fontSize,
      onTapNode: _tapNode,
      onLongPressNode: _longPressNode,
      onTapSlot: _tapSlot,
    );

    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      reverse: true, // 长表达式总是把光标一侧露出来
      child: ConstrainedBox(
        constraints: BoxConstraints(
          minWidth: MediaQuery.sizeOf(context).width - 32,
        ),
        child: Align(
          alignment: Alignment.centerRight,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
            child: renderer
                .slot(doc.root, SlotPath.root, fontSize, pad: 3)
                .child,
          ),
        ),
      ),
    );
  }
}

/// 节点树 → 排版盒子。一次 build 一个实例，持有这次渲染要用到的样式与回调。
class _Renderer {
  _Renderer({
    required this.doc,
    required this.scaler,
    required this.base,
    required this.scheme,
    required this.baseSize,
    required this.onTapNode,
    required this.onLongPressNode,
    required this.onTapSlot,
  });

  final ExprDoc doc;
  final TextScaler scaler;
  final TextStyle base;
  final ColorScheme scheme;

  /// 主字号。嵌套结构缩小时不会低于它的 [_minScale] 倍 ——
  /// 三层分式叠下来还剩 22×0.56≈12px，再小就没法读、也没法点了。
  final double baseSize;

  final void Function(SlotPath parent, int index, bool before) onTapNode;
  final void Function(SlotPath parent, int index) onLongPressNode;
  final void Function(SlotPath path, SeqNode seq) onTapSlot;

  /// 上下标、上下限的字号比例（LaTeX 的 \scriptstyle）。
  static const _scriptScale = 0.72;

  /// 分式里分子分母的比例（\scriptstyle 略大一点，因为要往里打字）。
  static const _fractionScale = 0.78;

  /// 缩小的下限。
  static const _minScale = 0.56;

  /// 竖线的粗细与两侧留白。
  static const _caretThickness = 2.5;
  static const _caretMargin = 1.5;

  double _shrink(double s) => math.max(s * _scriptScale, baseSize * _minScale);

  double _fracShrink(double s) =>
      math.max(s * _fractionScale, baseSize * _minScale);

  // ------------------------------------------------------------------ 样式

  /// 数学文字的统一样式。
  ///
  /// [height] 固定成 1.0 是有意的：字体自带的行距（约 1.16em）会在上下各塞进
  /// 几个像素的空白，量出来的 ascent/descent 跟着虚胖，于是"上和下离得太远"、
  /// 光标比字高出一截。压平之后 ascent+descent 正好等于字号，纵向怎么堆都服帖。
  TextStyle _style(
    double size, {
    bool italic = false,
    bool serif = true,
    Color? color,
  }) =>
      base.copyWith(
        fontSize: size,
        fontFamily: serif ? 'serif' : null,
        fontStyle: italic ? FontStyle.italic : FontStyle.normal,
        color: color ?? scheme.onSurface,
        height: 1.0,
        letterSpacing: 0,
      );

  /// 变量、数字：衬线体，字母斜体。
  TextStyle _litStyle(double size, {bool italic = false}) =>
      _style(size, italic: italic);

  /// 运算符、括号：正体。
  TextStyle _opStyle(double size) => _style(size, serif: false);

  /// 函数名：主题色，弱一点，和参数区分开。
  TextStyle _fnStyle(double size) =>
      _style(size, serif: false, color: scheme.primary);

  // ------------------------------------------------------------------ 工具

  /// 一段文字 → 盒子。度量走缓存（见 [measureGlyph]）。
  MathBox _text(String text, TextStyle style) => MathBox(
        measureGlyph(text, style, scaler),
        Text(text, style: style),
      );

  /// 给盒子套一层点击：左半边把光标放前面、右半边放后面，长按选中。
  ///
  /// 用 Builder 拿宽度：Builder 自身不是 RenderObject，`findRenderObject()`
  /// 会往下找到 GestureDetector 那个 box，尺寸正是节点的尺寸。
  MathBox _tappable(MathBox box, SlotPath parent, int index) => MathBox(
        box.metrics,
        Builder(
          builder: (inner) => GestureDetector(
            behavior: HitTestBehavior.opaque,
            onLongPress: () => onLongPressNode(parent, index),
            onTapDown: (d) {
              final r = inner.findRenderObject() as RenderBox?;
              final before = d.localPosition.dx < (r?.size.width ?? 0) / 2;
              onTapNode(parent, index, before);
            },
            // 结构自身是"占满"的，空白处也要能点中（分数横线附近尤其明显）
            child: box.child,
          ),
        ),
      );

  MathBox _highlighted(MathBox box) => MathBox(
        box.metrics,
        DecoratedBox(
          decoration: BoxDecoration(
            color: scheme.primary.withValues(alpha: 0.22),
            borderRadius: BorderRadius.circular(3),
          ),
          child: box.child,
        ),
      );

  // ------------------------------------------------------------ 光标与占位

  /// 光标。**常亮、不闪烁**。
  ///
  /// 高度刻意比文字矮一点（0.72+0.20 < 1.0em）：一来看着像文本光标而不是竖条，
  /// 二来它就不会成为槽里最高的东西 —— 光标左右移动时，整行的高度和基线纹丝不动。
  FlowItem _caret(double s) => FlowItem(
        caretBox(
          ascent: s * 0.72,
          descent: s * 0.20,
          thickness: _caretThickness,
          margin: _caretMargin,
          color: scheme.primary,
        ),
        // 对间距**透明**：不然"光标移到运算符旁边"会让运算符左右的空隙跟着跳。
        atom: null,
        // 固定 key 不会冲突：整个编辑区同时只有一根光标。
        // 加它是为了能写"打完字光标还在不在"的回归测试。
        key: const ValueKey('expr-caret'),
      );

  /// 空槽的示意小方框 —— 不显示的话用户不知道这儿能点。
  FlowItem _placeholder(double s, {required bool compact}) => FlowItem(
        placeholderBox(
          ascent: s * (compact ? 0.5 : 0.72),
          descent: s * (compact ? 0.12 : 0.20),
          width: s * (compact ? 0.42 : 0.55),
          color: scheme.outlineVariant,
        ),
        atom: null,
      );

  // ------------------------------------------------------------------ 槽

  /// 一个槽：把孩子按顺序排成一条基线，在光标位置插一根竖线。
  ///
  /// [pad] 是上下内边距。上下限这种要紧贴运算符的地方传 0。
  ///
  /// [hug] 给**上标/下标**这类必须紧贴底座的槽用：普通空槽会被撑成 26×30
  /// 的可点区，多出来的宽高居中一分配，左右各凭空多出约 10px、光标还被顶高，
  /// `x^□` 看起来就像指数飘在别处。hug 的空槽只留光标本身那么点地方。
  MathBox slot(
    SeqNode seq,
    SlotPath path,
    double s, {
    double pad = 3,
    bool compact = false,
    bool hug = false,
  }) {
    final focused = doc.cursor.sameSlotAs(path);
    final sel = doc.selection;
    final selectedHere = sel != null && !sel.isEmpty && sel.path.sameSlotAs(path);

    // 空槽只有一个光标那么宽，手指点不到 —— 而"点光标处弹粘贴"恰恰最常在
    // 空槽里用（先按 ln 再粘参数）。给个最小的可点面积。
    final minW = focused && seq.isEmpty ? (hug ? 8.0 : compact ? 22.0 : 26.0) : 0.0;
    final minH = focused && seq.isEmpty ? (hug ? 12.0 : compact ? 24.0 : 30.0) : 0.0;

    final items = <FlowItem>[];
    for (var i = 0; i < seq.children.length; i++) {
      if (focused && doc.cursor.offset == i) items.add(_caret(s));
      final node = seq.children[i];
      var box = this.node(node, path, i, s);
      if (selectedHere && i >= sel.start && i < sel.end) {
        box = _highlighted(box);
      }
      items.add(FlowItem(box, atom: _atomOfNode(node)));
    }
    if (focused && doc.cursor.offset >= seq.children.length) {
      items.add(_caret(s));
    }
    if (seq.isEmpty && !focused) items.add(_placeholder(s, compact: compact));

    final inner = flowOf(items, s);
    return _boxed(
      inner,
      pad: pad,
      focused: focused,
      minWidth: minW,
      minHeight: minH,
      horizontalPad: hug ? 0.5 : 2,
      onTap: () => onTapSlot(path, seq),
    );
  }

  /// 把流包成"一个槽"：补内边距、按需要撑到最小可点尺寸、铺上聚焦底色、
  /// 挂上"点空白处"的点击。
  ///
  /// 撑尺寸这一步**必须算进度量里**：父级看到的尺寸和真正渲染出来的尺寸得
  /// 一模一样，否则上下标的位置会跟实际差半个像素。
  MathBox _boxed(
    MathBox inner, {
    required double pad,
    required bool focused,
    double minWidth = 0,
    double minHeight = 0,
    double horizontalPad = 2,
    VoidCallback? onTap,
  }) {
    var width = inner.metrics.width + horizontalPad * 2;
    var ascent = inner.metrics.ascent + pad;
    var descent = inner.metrics.descent + pad;

    final extraH = math.max(0, minWidth - width);
    final extraV = math.max(0, minHeight - (ascent + descent));
    if (extraH > 0) width += extraH;
    if (extraV > 0) {
      ascent += extraV / 2;
      descent += extraV / 2;
    }

    final content = Container(
      padding: EdgeInsets.symmetric(
        horizontal: horizontalPad + extraH / 2,
        vertical: pad + extraV / 2,
      ),
      decoration: focused
          ? BoxDecoration(
              borderRadius: BorderRadius.circular(4),
              color: scheme.primary.withValues(alpha: 0.06),
            )
          : null,
      child: inner.child,
    );

    return MathBox(
      MathMetrics(width: width, ascent: ascent, descent: descent),
      onTap == null
          ? content
          : GestureDetector(
              onTap: onTap,
              behavior: HitTestBehavior.opaque,
              child: content,
            ),
    );
  }

  // ---------------------------------------------------------------- 节点

  MathBox node(ExprNode n, SlotPath parent, int index, double s) {
    final box = switch (n) {
      LitNode l => _literal(l, s),
      FuncNode f => _function(f, parent, index, s),
      FracNode f => _fraction(f, parent, index, s),
      PowNode p => _power(p, parent, index, s),
      GroupNode g => _group(g, parent, index, s),
      BraceNode b => _brace(b, parent, index, s),
      BigOpNode b => _bigOp(b, parent, index, s),
      PostfixNode p => _postfix(p, parent, index, s),
    };
    return _tappable(box, parent, index);
  }

  MathBox _literal(LitNode l, double s) {
    // 有显示名的（如 ANS）不加斜体 —— 它是缩写不是变量
    final isLetter =
        l.display == null && RegExp(r'^[A-Za-z]+$').hasMatch(l.text);
    final text = l.display ?? l.text;
    final style = _litStyle(s, italic: isLetter);
    final m = measureGlyph(text, style, scaler);

    // 最小宽度：`i`、`l`、`.` 这类窄字形，点击区只有字形那么宽（22 号字里
    // `i` 才 5~6px），手指点不中 —— 用户实测反馈"i 没法被选中"。0.55em
    // 只兜住真正窄的字形，`1 + 2` 这类常见写法不会被撑开。
    final w = math.max(m.width, baseSize * 0.55);

    return MathBox(
      MathMetrics(width: w, ascent: m.ascent, descent: m.descent),
      ConstrainedBox(
        constraints: BoxConstraints(minWidth: w),
        child: Text(text, style: style),
      ),
    );
  }

  /// 参数排成 `a, b, c`（逗号吃细空隙）。
  MathBox _argFlow(FuncNode f, SlotPath parent, int index, double s) {
    final items = <FlowItem>[];
    for (var i = 0; i < f.args.length; i++) {
      if (i > 0) {
        items.add(FlowItem(_text(',', _opStyle(s)), atom: MathAtom.punct));
      }
      items.add(FlowItem(
        slot(f.args[i], parent.push(index, i), s, pad: 1),
        atom: MathAtom.ord,
      ));
    }
    if (items.isEmpty) {
      items.add(FlowItem(
        slot(SeqNode(), parent.push(index, 0), s, pad: 1),
        atom: MathAtom.ord,
      ));
    }
    return flowOf(items, s);
  }

  MathBox _function(FuncNode f, SlotPath parent, int index, double s) {
    // 常见函数用**数学记号**显示，而不是代码式的 `Name(...)`。
    // 关键点：这里只改**怎么画**，不改槽本身 —— 参数槽还是原来那些，
    // 所以照样能点进去编辑、光标照样能进。
    if (f.args.length == 1) {
      if (f.name == 'Sqrt') return _radical(f, parent, index, s);
      if (f.name == 'Abs') return _bars(f, parent, index, s);
    }
    if (f.name == 'D' && f.args.length == 2) {
      return _derivative(f, parent, index, s);
    }
    if (f.name == 'Integrate' && f.args.length == 2) {
      return _integral(f, parent, index, s);
    }

    final args = _argFlow(f, parent, index, s);
    return flowOf([
      FlowItem(_text(f.name, _fnStyle(s * 0.9)), spaceAfter: 0.04),
      FlowItem(_delimited(args, '(', ')', s), atom: MathAtom.ord),
    ], s);
  }

  /// `Sqrt[x]` 画成 `√x`：一条连起来的折线盖住被开方数。
  ///
  /// 不用"√ 字符 + 一条上边框"：后者两边各按各的字形对齐，中间必然断开
  /// （用户实测反馈过"根号是断开的"）。
  MathBox _radical(FuncNode f, SlotPath parent, int index, double s) => radicalBox(
        content: slot(f.args.first, parent.push(index, 0), s, pad: 1),
        em: s,
        color: scheme.onSurface,
      );

  /// `Abs[x]` 画成 `|x|`。
  MathBox _bars(FuncNode f, SlotPath parent, int index, double s) => flowOf([
        FlowItem(_text('|', _opStyle(s * 1.1)), atom: MathAtom.open),
        FlowItem(slot(f.args.first, parent.push(index, 0), s, pad: 1)),
        FlowItem(_text('|', _opStyle(s * 1.1)), atom: MathAtom.close),
      ], s);

  /// `D[y, x]` 画成 `dy/dx`：分子是 d+被导函数，分母是 d+求导变量。
  ///
  /// 和 ∫ 一个思路 —— 只改**画法**，两个参数槽还是原来那两个，
  /// 照样能点进去编辑、光标照样能进。`d` 用正体（微分号的惯例，
  /// 和 ∫f dx 里那个 d 一致）。
  MathBox _derivative(FuncNode f, SlotPath parent, int index, double s) {
    final childSize = _fracShrink(s);
    MathBox side(int i) => flowOf([
          FlowItem(_text('d', _opStyle(childSize))),
          FlowItem(
            slot(f.args[i], parent.push(index, i), childSize,
                pad: 1, hug: true),
            spaceBefore: 0.02,
          ),
        ], childSize);
    return fractionBox(
      numerator: side(0),
      denominator: side(1),
      em: s,
      color: scheme.onSurface,
    );
  }

  /// `Integrate[f, x]` 画成 `∫ f dx`。
  ///
  /// 参数顺序被重排了（数学写法就是 ∫ … d…），但**槽还是那两个槽**，
  /// 所以光标和点击命中都不受影响。
  MathBox _integral(FuncNode f, SlotPath parent, int index, double s) => flowOf([
        FlowItem(_text('∫', _opStyle(s * 1.5)), atom: MathAtom.bigOp),
        FlowItem(slot(f.args[0], parent.push(index, 0), s, pad: 1),
            spaceBefore: 0.1),
        FlowItem(_text('d', _opStyle(s * 0.9)), spaceBefore: 0.08),
        FlowItem(slot(f.args[1], parent.push(index, 1), s, pad: 1)),
      ], s);

  /// 一对定界符套住内容：内容矮就用字形（字形比画的好看），高了就画。
  MathBox _delimited(MathBox content, String left, String right, double s) {
    if (!delimiterNeedsStretch(content.metrics, s)) {
      return flowOf([
        FlowItem(_text(left, _opStyle(s)), atom: MathAtom.open),
        FlowItem(content),
        FlowItem(_text(right, _opStyle(s)), atom: MathAtom.close),
      ], s);
    }
    return flowOf([
      FlowItem(
        stretchDelimiter(
          content: content.metrics,
          glyph: left,
          opening: true,
          em: s,
          color: scheme.onSurface,
        ),
        atom: MathAtom.open,
      ),
      FlowItem(content),
      FlowItem(
        stretchDelimiter(
          content: content.metrics,
          glyph: right,
          opening: false,
          em: s,
          color: scheme.onSurface,
        ),
        atom: MathAtom.close,
      ),
    ], s);
  }

  MathBox _group(GroupNode g, SlotPath parent, int index, double s) =>
      _delimited(slot(g.inner, parent.push(index, 0), s, pad: 1), '(', ')', s);

  MathBox _brace(BraceNode b, SlotPath parent, int index, double s) =>
      _delimited(slot(b.inner, parent.push(index, 0), s, pad: 1), '{', '}', s);

  MathBox _fraction(FracNode f, SlotPath parent, int index, double s) {
    final childSize = _fracShrink(s);
    return fractionBox(
      numerator: slot(f.num, parent.push(index, 0), childSize, pad: 1),
      denominator: slot(f.den, parent.push(index, 1), childSize, pad: 1),
      em: s,
      color: scheme.onSurface,
    );
  }

  /// 幂：底 + 抬高的指数。
  ///
  /// 指数的位置照 TeX 的 superscript 规则：抬的是**基线**，不是"把指数放到
  /// 底座顶边之上"。普通字符的字体 ascent 有 0.77em，但 x 的墨迹只有 0.44em
  /// 高，按 ascent 抬就会把 2 顶到字顶外面老远。TeX 用
  ///   u = max(0.45em, 底座高 − 0.386em)
  /// 作基线抬升量，于是 `x²` 的 2 下沿压在 x 的上半部（和输出框的 LaTeX 一致），
  /// 分式这种高底座则自动贴到顶上。
  MathBox _power(PowNode p, SlotPath parent, int index, double s) {
    final b = slot(p.base, parent.push(index, 0), s, pad: 1, hug: true);
    final e = slot(p.exp, parent.push(index, 1), _shrink(s), pad: 1, hug: true);

    final raise = math.max(s * 0.45, b.metrics.ascent - s * 0.386);

    return flowOf([
      FlowItem(b, atom: MathAtom.ord),
      FlowItem(e, atom: MathAtom.ord, raise: raise),
    ], s);
  }

  /// 转折号（阶乘）。紧贴操作数，不留空隙。
  MathBox _postfix(PostfixNode p, SlotPath parent, int index, double s) => flowOf([
        FlowItem(slot(p.operand, parent.push(index, 0), s, pad: 1),
            atom: MathAtom.ord),
        FlowItem(_text(p.op, _opStyle(s)), spaceBefore: 0.02),
      ], s);

  /// 大运算符：上下限画在**习惯位置**。
  ///
  ///   ∫ 上限定在上方、下限定在下方，后面接被积函数和 dx
  ///   ∑ / ∏ 同理，下限在下、上限在上
  ///   lim 的条件写在 "lim" 正下方（基线仍落在 "lim" 上）
  ///
  /// 关键是**大运算符的中心压在数学轴（约 0.25em）上**，而不是简单地上下居中：
  /// 轴高和 `+`、`=` 的横向中线齐平，一行里的 ∫ 和等号才看着是一条线上的东西。
  /// 这条也是 LaTeX 的规矩（TeXbook 附录 G）。
  MathBox _bigOp(BigOpNode b, SlotPath parent, int index, double s) {
    final body = slot(b.body, parent.push(index, 0), s, pad: 2);
    final variable = slot(b.variable, parent.push(index, 1), s, pad: 2);
    final limitSize = math.max(s * 0.55, baseSize * 0.40);
    final lower = slot(b.lower, parent.push(index, 2), limitSize,
        pad: 0, compact: true);
    final upper = slot(b.upper, parent.push(index, 3), limitSize,
        pad: 0, compact: true);

    if (b.kind == 'Limit') {
      // lim 下方写 "x→0"。三个元素**同一个字号**：框大小不同时居中对齐会让
      // 基线错开，横着的箭头就没法同时正对两端的 x 和数字。
      final under = flowOf([
        FlowItem(variable, atom: MathAtom.ord),
        FlowItem(_text('→', _opStyle(limitSize)), atom: MathAtom.rel),
        FlowItem(lower, atom: MathAtom.ord),
      ], limitSize);

      // 基线落在 "lim" 自己的基线上，条件挂在基线以下 —— lim 的写法就是这样。
      return flowOf([
        FlowItem(
          stackedOf(
            above: [_text('lim', _opStyle(s * 0.95))],
            below: [under],
            em: s,
            gap: MathSpace.limitGap,
          ),
          atom: MathAtom.bigOp,
          spaceAfter: 0.16,
        ),
        FlowItem(body, atom: MathAtom.ord),
      ], s);
    }

    final glyph = switch (b.kind) {
      'Integrate' => '∫',
      'Sum' => '∑',
      'Product' => '∏',
      _ => '∑',
    };
    final op = _text(glyph, _opStyle(s * 1.55));

    // 运算符中心压在数学轴上，上下限分别贴在上方/下方。
    final stack = axisStackedOf(
      middle: op,
      upper: upper,
      lower: lower,
      em: s,
    );

    if (b.kind == 'Integrate') {
      return flowOf([
        FlowItem(stack, atom: MathAtom.bigOp),
        FlowItem(body, atom: MathAtom.ord, spaceBefore: 0.12),
        FlowItem(_text('d', _opStyle(s * 0.9)), spaceBefore: 0.08),
        FlowItem(variable, atom: MathAtom.ord),
      ], s);
    }
    return flowOf([
      FlowItem(stack, atom: MathAtom.bigOp),
      FlowItem(body, atom: MathAtom.ord, spaceBefore: 0.12),
    ], s);
  }

  // -------------------------------------------------------------- 原子分类

  static final _letters = RegExp(r'^[A-Za-z]+$');
  static final _number = RegExp(r'^[0-9.]+$');

  /// 一个节点在水平流里算哪一类原子（决定它两边留多少空）。
  MathAtom _atomOfNode(ExprNode n) => switch (n) {
        LitNode l => atomOfText(l.display ?? l.text),
        BigOpNode _ => MathAtom.bigOp,
        FracNode _ => MathAtom.ord,
        _ => MathAtom.ord,
      };
}

/// 文字里最后一个字母/数字的位置 —— 序列化补乘号时要问"靠在一起会不会粘成一个词"。
bool _isWordChar(String c) => _Renderer._letters.hasMatch(c) ||
    _Renderer._number.hasMatch(c) ||
    c == '_';

/// 一段字面量文本在水平流里算哪一类原子。
///
/// 表里没有的一律当 ord —— 宁可少留空，也不要把 `x` 和 `y` 之间撑开。
MathAtom atomOfText(String raw) {
  final t = raw.trim();
  if (t.isEmpty) return MathAtom.ord;
  if (_isWordChar(t[0])) return MathAtom.ord;

  // 多字符运算符要先判，别被首字符骗了
  if (t.startsWith('->') || t.startsWith('/.')) return MathAtom.rel;
  if (t.startsWith('<=') || t.startsWith('>=')) return MathAtom.rel;

  return switch (t) {
    '+' || '-' || '−' || '*' || '×' || '÷' => MathAtom.bin,
    '=' || '==' || ':=' || '<' || '>' || '≤' || '≥' => MathAtom.rel,
    ',' => MathAtom.punct,
    '(' || '[' || '{' => MathAtom.open,
    ')' || ']' || '}' => MathAtom.close,
    _ => MathAtom.ord,
  };
}
