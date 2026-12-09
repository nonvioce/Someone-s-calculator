// `N <表达式> [位数]` 的参数解析：纯逻辑，不碰通道。
//
// 回归点：以前无条件把最后一个空格分隔的 token 当位数，
// `N Sin[1] + 2` 被截成 `N[Sin[1] +, 2]`。
import 'package:flutter_test/flutter_test.dart';

import 'package:cal/console_commands.dart';

void main() {
  group('末尾是位数', () {
    test('显式给位数：表达式和位数各归各位', () {
      final r = parseNArgs(['1/3', '15']);
      expect(r.expr, '1/3');
      expect(r.digits, '15');
    });

    test('表达式带空格：只去掉最后那个数字', () {
      final r = parseNArgs(['Sin[1]', '+', 'Cos[1]', '8']);
      expect(r.expr, 'Sin[1] + Cos[1]');
      expect(r.digits, '8');
    });

    test('括号配平的表达式后面接位数', () {
      final r = parseNArgs(['{1,', '2,', '3}', '10']);
      expect(r.expr, '{1, 2, 3}');
      expect(r.digits, '10');
    });
  });

  group('末尾不是位数', () {
    test('回归：N Sin[1] + 2 整行都是表达式', () {
      final r = parseNArgs(['Sin[1]', '+', '2']);
      expect(r.expr, 'Sin[1] + 2');
      expect(r.digits, kDefaultNDigits);
    });

    test('回归：N 1 + 2 整行都是表达式', () {
      final r = parseNArgs(['1', '+', '2']);
      expect(r.expr, '1 + 2');
      expect(r.digits, kDefaultNDigits);
    });

    test('只有一段参数：那个数是表达式，不是位数', () {
      final r = parseNArgs(['5']);
      expect(r.expr, '5');
      expect(r.digits, kDefaultNDigits);
    });

    test('末尾不是数字（字母）', () {
      final r = parseNArgs(['2', '*', 'Pi']);
      expect(r.expr, '2 * Pi');
      expect(r.digits, kDefaultNDigits);
    });

    test('末尾带小数点：不当位数', () {
      final r = parseNArgs(['1/3', '1.5']);
      expect(r.expr, '1/3 1.5');
      expect(r.digits, kDefaultNDigits);
    });

    test('末尾带负号：不当位数（更像是表达式的一部分）', () {
      final r = parseNArgs(['x', '-5']);
      expect(r.expr, 'x -5');
      expect(r.digits, kDefaultNDigits);
    });

    test('括号没配平：末尾的数字属于表达式', () {
      final r = parseNArgs(['{1,', '2', '3']);
      expect(r.expr, '{1, 2 3');
      expect(r.digits, kDefaultNDigits);
    });

    test('去掉末尾后停在逗号上：数字属于表达式', () {
      final r = parseNArgs(['Sin[1,', '2']);
      expect(r.expr, 'Sin[1, 2');
      expect(r.digits, kDefaultNDigits);
    });
  });

  test('没有参数：表达式为空、位数用默认', () {
    final r = parseNArgs(const []);
    expect(r.expr, '');
    expect(r.digits, kDefaultNDigits);
  });

  test('默认位数是 30（与帮助页文案一致）', () {
    expect(kDefaultNDigits, '30');
  });
}
