// 规则列表 → 书写习惯解列表的纯逻辑测试。
//
// 不依赖通道、不依赖 Flutter：solution_rules.dart 里全是纯函数，
// 而「认错形状」的后果是把普通结果改坏，所以边界必须钉死在这里。
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/solution_rules.dart';

/// 方便断言：`(组数, 每组的 (变量, 值) 列表)`。
List<List<(String, String)>> shape(List<SolutionGroup>? g) =>
    g == null ? const [] : [for (final x in g) x.assigns];

void main() {
  group('识别形状', () {
    test('多解：{{x->-1},{x->1}} → 2 组、变量 x、值 -1 / 1', () {
      final g = parseSolutionRules('{{x->-1},{x->1}}');
      expect(g, isNotNull);
      expect(g!.length, 2);
      expect(shape(g), [
        [('x', '-1')],
        [('x', '1')],
      ]);
      // 组序号从 1 开始
      expect(g[0].index, 1);
      expect(g[1].index, 2);
    });

    test('单解带一层花括号：{x->-1}', () {
      expect(shape(parseSolutionRules('{x->-1}')), [
        [('x', '-1')],
      ]);
    });

    test('裸规则（不带花括号）：x->-1', () {
      expect(shape(parseSolutionRules('x->-1')), [
        [('x', '-1')],
      ]);
    });

    test('值里有分数：x->1/2', () {
      expect(shape(parseSolutionRules('x->1/2')), [
        [('x', '1/2')],
      ]);
    });

    test('值里有函数：{x->Sqrt[2]}', () {
      expect(shape(parseSolutionRules('{x->Sqrt[2]}')), [
        [('x', 'Sqrt[2]')],
      ]);
    });

    test('值里的逗号在括号内，不会被切开：{x->Root[f,1]}', () {
      expect(shape(parseSolutionRules('{x->Root[f,1]}')), [
        [('x', 'Root[f,1]')],
      ]);
    });

    test('箭头两边带空格也认', () {
      expect(shape(parseSolutionRules('{ x -> -1 }')), [
        [('x', '-1')],
      ]);
    });

    test('方程组的一个解：{x->1,y->2} 是**一组**两个赋值', () {
      final g = parseSolutionRules('{x->1,y->2}');
      expect(g!.length, 1);
      expect(shape(g), [
        [('x', '1'), ('y', '2')],
      ]);
    });

    test('方程组多个解：{{x->1,y->2},{x->3,y->4}}', () {
      final g = parseSolutionRules('{{x->1,y->2},{x->3,y->4}}');
      expect(g!.length, 2);
      expect(shape(g), [
        [('x', '1'), ('y', '2')],
        [('x', '3'), ('y', '4')],
      ]);
    });

    test('空解 {} → 空列表（调用方显示「无解」），不是 null', () {
      final g = parseSolutionRules('{}');
      expect(g, isNotNull);
      expect(g, isEmpty);
    });

    test('规则和组混着来 → null（形状说不清，不猜）', () {
      expect(parseSolutionRules('{{x->1},y->2}'), isNull);
    });

    test('左值不是变量名 → null', () {
      expect(parseSolutionRules('{2x->1}'), isNull);
      expect(parseSolutionRules('{f[x]->1}'), isNull);
    });

    test('括号不配平 → null', () {
      expect(parseSolutionRules('{{x->1}'), isNull);
      expect(parseSolutionRules('{x->1}}'), isNull);
    });

    test('尾逗号不猜', () {
      expect(parseSolutionRules('{x->1,}'), isNull);
    });
  });

  group('普通结果绝不能被误判', () {
    test('普通嵌套列表 {{1,2},{3,4}} → null（没有 ->）', () {
      expect(parseSolutionRules('{{1,2},{3,4}}'), isNull);
    });

    test('矩阵 / 向量里没有箭头 → null', () {
      for (final t in ['{1,2,3}', '{{1,2},{3,4}}', '{1}']) {
        expect(parseSolutionRules(t), isNull, reason: t);
      }
    });

    test('普通表达式 → null', () {
      for (final t in [
        'x^3/3',
        '1/3',
        'Sqrt[2]',
        '2*I',
        '-1',
        'Infinity',
        'Sin[x]+Cos[2x]',
        '',
        '   ',
      ]) {
        expect(parseSolutionRules(t), isNull, reason: t);
      }
    });

    test('带字符串的结果 → null（引号里的逗号/箭头说不清）', () {
      expect(parseSolutionRules('{"a->b"}'), isNull);
    });

    test('代入表达式的结果 x/. x -> 3 里的箭头不在规则形状上 → null', () {
      // 左值 `x/. x` 不是变量名，认不出来
      expect(parseSolutionRules('x/. x -> 3'), isNull);
    });
  });

  group('编号规则', () {
    test('同变量多解 → x_1 / x_2', () {
      final g = parseSolutionRules('{{x->-1},{x->1}}')!;
      expect(solutionSubscript(g, 0, 'x'), 1);
      expect(solutionSubscript(g, 1, 'x'), 2);
    });

    test('单解不编号（只有一个解时没人写 x_1）', () {
      final g = parseSolutionRules('{x->-1}')!;
      expect(solutionSubscript(g, 0, 'x'), isNull);
    });

    test('方程组：每个变量各自从 1 开始编号', () {
      final g = parseSolutionRules('{{x->1,y->2},{x->3,y->4}}')!;
      expect(solutionSubscript(g, 0, 'x'), 1);
      expect(solutionSubscript(g, 0, 'y'), 1);
      expect(solutionSubscript(g, 1, 'x'), 2);
      expect(solutionSubscript(g, 1, 'y'), 2);
    });

    test('变量只在部分解里出现：按它自己出现的次数编号', () {
      final g = parseSolutionRules('{{x->1,y->2},{x->3}}')!;
      expect(solutionSubscript(g, 0, 'x'), 1);
      expect(solutionSubscript(g, 1, 'x'), 2);
      expect(solutionSubscript(g, 0, 'y'), isNull); // y 只有一个解
    });

    test('方程组单解：都不编号', () {
      final g = parseSolutionRules('{x->1,y->2}')!;
      expect(solutionSubscript(g, 0, 'x'), isNull);
      expect(solutionSubscript(g, 0, 'y'), isNull);
    });
  });

  group('TeX 渲染', () {
    test('单变量多解：x_{1}=-1', () {
      final g = parseSolutionRules('{{x->-1},{x->1}}')!;
      expect(solutionLineTex(g, 0), r'x_{1}=-1');
      expect(solutionLineTex(g, 1), r'x_{2}=1');
    });

    test('单解不编号：x=-1', () {
      final g = parseSolutionRules('{x->-1}')!;
      expect(solutionLineTex(g, 0), 'x=-1');
    });

    test('方程组一行里逗号分隔，每个变量各自编号', () {
      final g = parseSolutionRules('{{x->1,y->2},{x->3,y->4}}')!;
      expect(solutionLineTex(g, 0), r'x_{1}=1,\;y_{1}=2');
      expect(solutionLineTex(g, 1), r'x_{2}=3,\;y_{2}=4');
    });

    test('值转 TeX：分数、根号、负号在分式外面', () {
      expect(symjaValueToTex('1/2'), r'\frac{1}{2}');
      expect(symjaValueToTex('-1/2'), r'-\frac{1}{2}');
      expect(symjaValueToTex('Sqrt[2]'), r'\sqrt{2}');
      expect(symjaValueToTex('-1'), '-1');
      expect(symjaValueToTex('2*x'), r'2 \cdot x');
      expect(symjaValueToTex('x^2'), 'x^{2}');
      expect(symjaValueToTex('Pi'), r'\pi');
      expect(symjaValueToTex('Infinity'), r'\infty');
      expect(symjaValueToTex('Root[f,1]'), r'\mathrm{Root}\left[f, 1\right]');
    });

    test('圆括号函数调用：Sqrt(x) / Cos(x) / Log(x)', () {
      expect(symjaValueToTex('Sqrt(2)'), r'\sqrt{2}');
      expect(symjaValueToTex('Cos(x)'), r'\mathrm{Cos}\left(x\right)');
      expect(symjaValueToTex('Log(x)'), r'\mathrm{Log}\left(x\right)');
      // 方括号形式照旧；括号按实际来源保留，方/圆不混。
      expect(symjaValueToTex('Sqrt[3]'), r'\sqrt{3}');
      expect(symjaValueToTex('Root(f,1)'), r'\mathrm{Root}\left(f, 1\right)');
    });

    test('Symja 的圆括号嵌套形状不再退回纯文本', () {
      // Solve[x^4-x+1==0,x] 一类结果的实际形状。
      const value = '-Sqrt((4*2^(1/3))/(27+I*Sqrt(3)))/2'
          '-Sqrt((4*2^(1/3))/(27-I*Sqrt(3)))/2';
      final tex = symjaValueToTex(value);
      expect(tex, isNotNull);
      expect(tex, contains(r'\sqrt'));
      expect(tex, contains(r'\mathrm{i}'));

      // 整行也要能转：之前这里会返回 null，退回裸文本。
      final g = parseSolutionRules('{{x->$value},{x->$value}}')!;
      final line = solutionLineTex(g, 0);
      expect(line, isNotNull);
      expect(line, startsWith('x_{1}='));
      expect(line, contains(r'\sqrt'));
    });

    test('虚数单位与自然常数：I → \\mathrm{i}，E → \\mathrm{e}', () {
      expect(symjaValueToTex('I'), r'\mathrm{i}');
      expect(symjaValueToTex('-I'), r'-\mathrm{i}');
      expect(symjaValueToTex('E'), r'\mathrm{e}');
      expect(symjaValueToTex('E^2'), r'\mathrm{e}^{2}');
    });

    test('乘法不会被误判成函数调用', () {
      expect(symjaValueToTex('2*(x+1)'), r'2 \cdot (x+1)');
      expect(symjaValueToTex('2*(x+1)'), isNot(contains(r'\mathrm')));
      expect(symjaValueToTex('x*(y+1)'), r'x \cdot (y+1)');
    });

    test('认不出的值 → null（调用方整行退回纯文本）', () {
      expect(symjaValueToTex('x@y'), isNull);
      expect(symjaValueToTex('x_'), isNull); // 下划线在 TeX 里是下标
      expect(symjaValueToTex('x==1'), isNull);
      expect(symjaValueToTex(''), isNull);
    });

    test('变量名带 _ / \$ → 整行 null（TeX 里会渲染错）', () {
      final g = parseSolutionRules(r'{x$1->2}')!;
      expect(solutionLineTex(g, 0), isNull);
    });

    test('纯文本退路：x_1 = -1', () {
      final g = parseSolutionRules('{{x->-1},{x->1}}')!;
      expect(solutionPlainLine(g, 0), 'x_1 = -1');
      expect(solutionPlainLine(g, 1), 'x_2 = 1');
    });

    test('越界的行号不炸', () {
      final g = parseSolutionRules('{x->-1}')!;
      expect(solutionLineTex(g, 5), isNull);
      expect(solutionPlainLine(g, -1), '');
    });
  });
}
