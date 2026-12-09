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

    test('已知陷阱：光标还在括号里就按 ^，底只有最后一个节点', () {
      // 这是「看起来没展开」的另一条成因：Expand[(x+1^2)] 展开后就是 x+1。
      // 断言写死当前行为，下一批次若改 takeLeft 语义，这里会红。
      final d = ExprDoc();
      d.makeFunction('Expand');
      d.makeGroup();
      d.insertChar('x');
      d.insert(LitNode('+'));
      d.insertChar('1');
      d.makePower(); // 光标仍在 GroupNode 内部
      d.insertChar('2');
      expect(d.toSymja(), 'Expand[(x+1^2)]');
    });
  });
}
