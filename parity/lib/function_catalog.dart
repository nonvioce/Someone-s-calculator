// 函数面板目录：由 native/app/src/main/assets/functions.json（Giac 小写函数集）同步生成。
// 生成物同时写进 golden.json 的 functions 段；Kotlin 侧 FunctionCatalogTest 逐项全等断言。
import '../../lib/symja_functions.dart';

class FunctionGroupSpec {
  const FunctionGroupSpec(this.id, this.title, this.names);
  final String id;
  final String title;
  final List<String> names;
}

const List<FunctionGroupSpec> kFunctionGroups = <FunctionGroupSpec>[
  FunctionGroupSpec('basic', '基本数学', <String>['abs', 'sign', 'max', 'min', 'sqrt', 'surd', 'exp', 'log', 'log10', 'logb', 'floor', 'ceil', 'round', 'factorial', 'binomial', 'comb', 'evalf', 'approx']),
  FunctionGroupSpec('trig', '三角', <String>['sin', 'cos', 'tan', 'cot', 'sec', 'csc', 'asin', 'acos', 'atan', 'acot', 'asec', 'acsc', 'trigexpand', 'trig2exp', 'exp2trig']),
  FunctionGroupSpec('hyperbolic', '双曲', <String>['sinh', 'cosh', 'tanh', 'asinh', 'acosh', 'atanh']),
  FunctionGroupSpec('calculus', '微积分', <String>['diff', 'integrate', 'limit', 'sum', 'product', 'series', 'dsolve', 'rsolve', 'laplace', 'ilaplace']),
  FunctionGroupSpec('algebra', '代数', <String>['expand', 'factor', 'simplify', 'normal', 'ratnormal', 'partfrac', 'collect', 'numer', 'denom', 'coeff', 'coeffs', 'resultant', 'subst']),
  FunctionGroupSpec('equation', '方程', <String>['solve', 'fsolve', 'zeros', 'linsolve', 'proot', 'realroot']),
  FunctionGroupSpec('matrix', '线性代数', <String>['det', 'inverse', 'transpose', 'eigenvals', 'eigenvectors', 'matpow', 'rank', 'trace', 'norm', 'identity', 'rref', 'dot', 'cross', 'charpoly']),
  FunctionGroupSpec('numberTheory', '数论组合', <String>['gcd', 'lcm', 'irem', 'iquo', 'idivis', 'ifactor', 'isprime', 'nextprime', 'prevprime', 'ithprime', 'perm']),
  FunctionGroupSpec('special', '特殊函数', <String>['Gamma', 'Beta', 'Zeta', 'erf', 'erfc', 'BesselJ', 'BesselY', 'BesselI', 'BesselK', 'bernoulli']),
  FunctionGroupSpec('stats', '统计', <String>['mean', 'median', 'variance', 'covariance', 'correlation', 'quantile']),
  FunctionGroupSpec('list', '列表', <String>['size', 'sort', 'revlist', 'concat', 'append', 'prepend', 'inter', 'seq']),
  FunctionGroupSpec('complex', '复数', <String>['re', 'im', 'conj', 'arg']),
  FunctionGroupSpec('polynomial', '多项式', <String>['pcar', 'iquorem']),
];

Map<String, Object?> buildFunctionCatalog() {
  final known = kSymjaFunctions.toSet();
  final seen = <String>{};
  final groupOf = <String, String>{};

  for (final g in kFunctionGroups) {
    for (final name in g.names) {
      if (!known.contains(name)) {
        throw StateError('分组 ${g.id} 含未知函数：$name');
      }
      if (!seen.add(name)) {
        throw StateError('函数重复分组：$name');
      }
      groupOf[name] = g.id;
    }
  }
  if (seen.length != known.length) {
    final missing = known.difference(seen).toList()..sort();
    throw StateError('还有函数没有分组：$missing');
  }

  final helpOf = kSymjaFunctionHelp;
  final functionsJson = <Map<String, Object?>>[];
  for (final name in kSymjaFunctions) {
    final help = helpOf[name];
    if (help == null) throw StateError('缺少中文说明：$name');
    functionsJson.add(<String, Object?>{
      'name': name,
      'help': help,
      'group': groupOf[name],
    });
  }

  final constantsJson = <Map<String, Object?>>[];
  for (final name in kSymjaConstants) {
    final help = helpOf[name];
    if (help == null) throw StateError('缺少常量说明：$name');
    constantsJson.add(<String, Object?>{'name': name, 'help': help});
  }

  return <String, Object?>{
    'functions': functionsJson,
    'constants': constantsJson,
    'groups': <Map<String, Object?>>[
      for (final g in kFunctionGroups)
        <String, Object?>{'id': g.id, 'title': g.title, 'names': g.names},
    ],
    'constantGroup': <String, Object?>{
      'id': 'constants',
      'title': '常量',
      'names': kSymjaConstants,
    },
    'counts': <String, Object?>{
      'functions': kSymjaFunctions.length,
      'constants': kSymjaConstants.length,
      'groups': kFunctionGroups.length,
    },
  };
}
