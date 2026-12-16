import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

import 'package:cal/tools/core_util.dart';
import 'package:cal/tools/group_allocation_core.dart';
import 'package:cal/tools/histogram_core.dart';

/// 批次 32：Dart 侧 formatNumber / toolEps / group_allocation / golden 边界。
void main() {
  test('formatNumber 与 Kotlin 同为 12 位有效数字（含指数阈值）', () {
    expect(formatNumber(0), '0');
    expect(formatNumber(-0.0), '0');
    expect(formatNumber(double.nan), 'NaN');
    expect(formatNumber(double.infinity), 'Infinity');
    expect(formatNumber(double.negativeInfinity), '-Infinity');
    expect(formatNumber(1), '1');
    expect(formatNumber(1 / 3), '0.333333333333');
    expect(formatNumber(123.456), '123.456');
    expect(formatNumber(123456789012), '123456789012');
    expect(formatNumber(1e12), '1.00000000000e+12');
    expect(formatNumber(1.23456789012345e15), '1.23456789012e+15');
    expect(formatNumber(1e-7), '1.00000000000e-7');
    expect(formatNumber(1.23456789012345e-6), '0.00000123456789012');
  });

  test('toolEps 是绝对容差 1e-9（期望和校验边界）', () {
    expect(toolEps, 1e-9);
    // 1e-10 偏差接受，1e-7 偏差拒绝。
    final ok = computeHistogram(
      a: 0,
      d: 1,
      frequencies: const [0.9999999999],
    );
    expect(ok.heights.length, 1);
    expect(
      () => computeHistogram(
        a: 0,
        d: 1,
        frequencies: const [0.9999999],
      ),
      throwsA(isA<ToolInputException>().having(
        (e) => e.message,
        'message',
        contains('各组频率之和必须为 1'),
      )),
    );
  });

  test('group_allocation 页面与 core 都限制 n/k <= 20', () {
    expect(
      () => computeGroupAllocation(n: 21, k: 1),
      throwsA(isA<ToolInputException>().having(
        (e) => e.message,
        'message',
        'n 过大（上限 20）',
      )),
    );
    final page = File('lib/tools/group_allocation.dart').readAsStringSync();
    expect(page.contains('if (n > 20)'), isTrue);
    expect(page.contains('if (k > 20)'), isTrue);
  });

  test('golden 空槽用例带可重放 op（不再 ops=[]）', () {
    final golden = File('parity/bin/generate_golden.dart').readAsStringSync();
    expect(golden.contains("_docCase('空槽序列化成 Null', [_clear])"), isTrue);
  });
}
