// 「精确 / 近似」模式的纯逻辑测试 + 函数面板路径的序列化回归。
//
// 不依赖原生通道：symja_mode.dart 里全是纯函数，ExprDoc 也不碰 Flutter。
// 这两件事正是「Expand 看起来没展开」的两条成因，所以边界钉在这里。
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/expr_node.dart';
import 'package:cal/symja_mode.dart';

void main() {
  group('是否该套近似包装', () {
    test('没开近似就什么都不做', () {
      expect(
        shouldApplyApproximation('Expand[(x+1)^2]', approximate: false),
        isFalse,
      );
    });

    test('开了近似、表达式是纯符号运算 —— 照样走「先精确求值」这条路', () {
      // 注意：这一层只判断"要不要考虑近似"，不判断结果。
      // 结果是不是数值由 isNumericResultText 说了算。
      expect(
        shouldApplyApproximation('Expand[(x+1)^2]', approximate: true),
        isTrue,
      );
    });

    test('赋值表达式不参与近似（否则赋值会被变成求值）', () {
      expect(shouldApplyApproximation('a = 1/3', approximate: true), isFalse);
      expect(
        shouldApplyApproximation('f[x_] := x^2', approximate: true),
        isFalse,
      );
    });

    test('方程里的 == 不算赋值', () {
      expect(
        shouldApplyApproximation('Solve[x^2-1==0, x]', approximate: true),
        isTrue,
      );
    });

    test('空表达式不参与', () {
      expect(shouldApplyApproximation('   ', approximate: true), isFalse);
    });
  });

  group('结果是否可近似', () {
    test('纯数值结果可以取近似', () {
      for (final t in ['2', '-3', '0.5', '1/3', '1.0*10^-20']) {
        expect(isNumericResultText(t), isTrue, reason: t);
      }
    });

    test('符号结果**绝不**改写 —— Expand 展开出来的多项式就在这一类', () {
      for (final t in [
        '1+2*x+x^2', // Expand[(x+1)^2]
        'x^3/3',
        'Sqrt[2]',
        '2*I',
        'Infinity',
        '{1,2}',
      ]) {
        expect(isNumericResultText(t), isFalse, reason: t);
      }
    });

    test('空结果与纯符号都不算数值', () {
      expect(isNumericResultText(''), isFalse);
      expect(isNumericResultText('   '), isFalse);
      expect(isNumericResultText('x'), isFalse);
    });
  });

  group('近似包装只包结果', () {
    test('包的是**结果文本**，不是用户表达式', () {
      // 旧实现包的是用户表达式：N[Round[Expand[(x+1)^2], 1/10^15]] ——
      // Round 拿到的不是数，符号结果就毁在这一层。
      expect(approximateResultExpr('2', 15), 'N[Round[2, 1/10^15]]');
      expect(approximateResultExpr('1/3', 10), 'N[Round[1/3, 1/10^10]]');
    });

    test('符号结果根本走不到包装（isNumericResultText 拦下）', () {
      final text = '1+2*x+x^2';
      expect(isNumericResultText(text), isFalse);
      // 也就是说：approximateResultExpr 永远不会被这种文本调用
    });
  });

  group('函数面板路径序列化（Expand 回归）', () {
    test('面板选 Expand → 敲 (x+1) → 走出括号 → ^2 得到 Expand[(x+1)^2]', () {
      final d = ExprDoc();
      d.makeFunction('Expand'); // calculator_page.dart 的 _showPalette 走这句
      d.makeGroup();
      d.insertChar('x');
      d.insert(LitNode('+'));
      d.insertChar('1');
      d.moveCursor(1); // 走出括号，^ 才会以整组为底
      d.makePower();
      d.insertChar('2');
      expect(d.toSymja(), 'Expand[(x+1)^2]');
    });

    test('空参数槽序列化成 Null（Symja 会明确报错，不会静默算错）', () {
      final d = ExprDoc();
      d.makeFunction('Expand');
      expect(d.toSymja(), 'Expand[Null]');
    });

    test('光标还在括号里就按 ^：只作用于左边节点（产品行为变更）', () {
      // **产品行为变更**：旧行为把整个括号组当底，得到 Expand[(x+1)^2]；
      // 现在括号内按 ^ 只取左边一个节点，得到 Expand[(x+1^2)]，幂仍在
      // 括号里。要让 Expand 作用于整组，需先走出括号再按 ^（见上一条用例）。
      final d = ExprDoc();
      d.makeFunction('Expand');
      d.makeGroup();
      d.insertChar('x');
      d.insert(LitNode('+'));
      d.insertChar('1');
      d.makePower(); // 光标仍在 GroupNode 内部末尾
      d.insertChar('2');
      expect(d.toSymja(), 'Expand[(x+1^2)]');
    });

    test('光标不在括号末尾时按 ^：同样是组内局部幂', () {
      // 先把 x+1 打完，再把光标退回 x 之后（offset 1，槽里还有 3 个节点）。
      final d = ExprDoc();
      d.makeGroup();
      d.insertChar('x');
      d.insert(LitNode('+'));
      d.insertChar('1');
      d.cursor = const SlotPath(<SlotStep>[SlotStep(0, 0)], 1);
      d.makePower();
      d.insertChar('2');
      expect(d.toSymja(), '(x^2+1)');
    });

    test('空括号组里按 ^：括号保留，得到空底幂', () {
      final d = ExprDoc();
      d.makeGroup();
      d.makePower();
      d.insertChar('2');
      expect(d.toSymja(), '(Null^2)');
    });

    test('括号外按 ^ 仍是标准优先级：x+1^2', () {
      final d = ExprDoc();
      d.insertChar('x');
      d.insert(LitNode('+'));
      d.insertChar('1');
      d.makePower();
      d.insertChar('2');
      expect(d.toSymja(), 'x+1^2');
    });

    test('括号内末尾按 /：分数建在括号内，只取左边一个节点（产品行为变更）', () {
      // **产品行为变更**：旧行为把整组摘出来当分子，得到 (x+1)/2；现在分数
      // 直接建在括号里，得到 (x+1/2)，括号仍括住整个式子。
      final d = ExprDoc();
      d.makeGroup();
      d.insertChar('x');
      d.insert(LitNode('+'));
      d.insertChar('1');
      d.makeFraction();
      d.insertChar('2');
      expect(d.toSymja(), '(x+1/2)');
    });
  });

  group('函数头大小写纠正', () {
    test('小写函数头被改写成 Symja 认的写法，并给出提示', () {
      final (expr, note) = normalizeFunctionCase('expand[(x+1)^2]');
      expect(expr, 'Expand[(x+1)^2]');
      expect(note, '（已按 Symja 语法改写为 Expand[(x+1)^2]）');
    });

    test('全大写同样纠正', () {
      final (expr, note) = normalizeFunctionCase('EXPAND[x]');
      expect(expr, 'Expand[x]');
      expect(note, isNotNull);
    });

    test('单字母一律不动（n / i / e 撞常量与变量）', () {
      for (final s in ['n[1/3]', 'i', 'e', 'x', 'N[1/3]', 'I', 'E']) {
        final (expr, note) = normalizeFunctionCase(s);
        expect(expr, s, reason: s);
        expect(note, isNull, reason: s);
      }
    });

    test('命令行不参与改写', () {
      for (final s in ['del x', 'del expand[x]', 'N 1/3 30', 'help', 'vars']) {
        final (expr, note) = normalizeFunctionCase(s);
        expect(expr, s, reason: s);
        expect(note, isNull, reason: s);
      }
    });

    test('大小写已经正确的不动、也不出提示', () {
      final (expr, note) = normalizeFunctionCase('Expand[x]');
      expect(expr, 'Expand[x]');
      expect(note, isNull);
    });

    test('赋值的右值被改写，左值的用户定义不动', () {
      final (expr, note) = normalizeFunctionCase('x = expand[(x+1)^2]');
      expect(expr, 'x = Expand[(x+1)^2]');
      expect(note, '（已按 Symja 语法改写为 x = Expand[(x+1)^2]）');

      // 左边的 f[x_] 是用户自己的定义，绝不能被改成 F[x_]
      final (def, defNote) = normalizeFunctionCase('f[x_] := factor[x^2-1]');
      expect(def, 'f[x_] := Factor[x^2-1]');
      expect(defNote, isNotNull);
    });

    test('不是函数头的标识符不动（变量名不是函数名）', () {
      for (final s in ['expand', '2expand[x]', 'x*factor', 'foo[x]']) {
        final (expr, note) = normalizeFunctionCase(s);
        expect(expr, s, reason: s);
        expect(note, isNull, reason: s);
      }
    });
  });
}
