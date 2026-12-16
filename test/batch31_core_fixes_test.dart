import 'package:flutter_test/flutter_test.dart';

import 'package:cal/tools/bisection_core.dart';

void main() {
  test('二分法：极大异号区间不因 hi-lo 溢出而误报端点无定义', () {
    final r = computeBisection(
      f: (x) => x,
      a: -1e308,
      b: 1e308,
      tolerance: 1e-6,
      maxIterations: 10,
    );
    expect(r.root, 0.0);
    expect(r.iterations, 1);
    expect(r.error, 0.0);
    expect(r.rows.length, 1);
  });

  test('二分法：普通区间行为不变（x^3-x-2 区间 [1,2]）', () {
    final r = computeBisection(
      f: (x) => x * x * x - x - 2,
      a: 1,
      b: 2,
      tolerance: 1e-4,
      maxIterations: 100,
    );
    expect(r.iterations, 14);
    expect(r.root, closeTo(1.52142333984375, 1e-12));
  });
}
