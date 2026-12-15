// 函数面板目录：唯一的名字 / 中文说明来源是 lib/symja_functions.dart。
// 这里只补分组（面板展示用），并校验：
//   · 每个分组里的名字都真实存在于 kSymjaFunctions；
//   · 没有重名、没有漏项（总数与 kSymjaFunctions 完全一致）。
// 生成物同时写进 golden.json 的 functions 段与 assets/functions.json，
// Kotlin 侧 FunctionCatalogTest 断言两边数量、名称集合、分组全等。
import '../../lib/symja_functions.dart';

class FunctionGroupSpec {
  const FunctionGroupSpec(this.id, this.title, this.names);
  final String id;
  final String title;
  final List<String> names;
}

/// 面板分组（18 组）。顺序即 UI 里的展示顺序；names 仅作为分组归属，
/// 校验时会与 Dart 源码里的 218 个函数做全等比对。
const List<FunctionGroupSpec> kFunctionGroups = <FunctionGroupSpec>[
  FunctionGroupSpec('basic', '基本数学', <String>[
    'Abs', 'Sign', 'Max', 'Min', 'Sqrt', 'Power', 'Exp', 'Log', 'Log10', 'Log2',
  ]),
  FunctionGroupSpec('trig', '三角', <String>[
    'Sin', 'Cos', 'Tan', 'Cot', 'Sec', 'Csc',
    'ArcSin', 'ArcCos', 'ArcTan', 'ArcCot', 'ArcSec', 'ArcCsc',
    'TrigExpand', 'TrigReduce', 'TrigToExp', 'ExpToTrig',
  ]),
  FunctionGroupSpec('hyperbolic', '双曲', <String>[
    'Sinh', 'Cosh', 'Tanh', 'Coth', 'Sech', 'Csch',
    'ArcSinh', 'ArcCosh', 'ArcTanh', 'ArcCoth', 'ArcSech', 'ArcCsch',
  ]),
  FunctionGroupSpec('calculus', '微积分', <String>[
    'D', 'Derivative', 'Integrate', 'Limit', 'Sum', 'Product', 'Series', 'DSolve',
  ]),
  FunctionGroupSpec('algebra', '代数', <String>[
    'Expand', 'Factor', 'Simplify', 'FullSimplify', 'Together', 'Apart',
    'Cancel', 'ExpandAll', 'Collect', 'Coefficient', 'Numerator', 'Denominator',
  ]),
  FunctionGroupSpec('equation', '方程', <String>[
    'Solve', 'NSolve', 'Reduce', 'FindRoot', 'Eliminate', 'Roots',
  ]),
  FunctionGroupSpec('matrix', '矩阵', <String>[
    'Det', 'Inverse', 'Transpose', 'Eigenvalues', 'Eigenvectors', 'MatrixPower',
    'MatrixRank', 'Tr', 'Norm', 'IdentityMatrix', 'DiagonalMatrix', 'RowReduce',
    'Dot', 'Cross', 'LinearSolve', 'LeastSquares', 'QRDecomposition',
    'LUDecomposition', 'CholeskyDecomposition', 'SingularValueDecomposition',
  ]),
  FunctionGroupSpec('polynomial', '多项式', <String>[
    'PolynomialQ', 'PolynomialQuotient', 'PolynomialRemainder', 'PolynomialGCD',
    'PolynomialLCM', 'CoefficientList', 'Exponent', 'Variables',
  ]),
  FunctionGroupSpec('numberTheory', '数论组合', <String>[
    'Prime', 'PrimeQ', 'NextPrime', 'PrimePi', 'FactorInteger', 'GCD', 'LCM',
    'Mod', 'Divisors', 'EulerPhi', 'MoebiusMu', 'DivisorSigma', 'JacobiSymbol',
    'Factorial', 'Binomial', 'Multinomial', 'Permutations', 'Fibonacci', 'LucasL',
    'BernoulliB', 'StirlingS1', 'StirlingS2', 'CatalanNumber', 'PartitionsP',
  ]),
  FunctionGroupSpec('special', '特殊函数', <String>[
    'Gamma', 'Beta', 'Erf', 'Erfc', 'BesselJ', 'BesselY', 'BesselI', 'BesselK',
    'HermiteH', 'LaguerreL', 'LegendreP', 'ChebyshevT', 'ChebyshevU', 'Zeta',
    'PolyGamma', 'HarmonicNumber',
  ]),
  FunctionGroupSpec('stats', '统计', <String>[
    'Mean', 'Median', 'Variance', 'StandardDeviation', 'Covariance', 'Correlation',
    'Quantile', 'Quartiles',
  ]),
  FunctionGroupSpec('list', '列表', <String>[
    'Table', 'Range', 'Length', 'First', 'Last', 'Rest', 'Most', 'Take', 'Drop',
    'Join', 'Append', 'Prepend', 'Insert', 'Delete', 'Select', 'Map', 'Apply',
    'Sort', 'Reverse', 'Flatten', 'Partition', 'Riffle', 'Split', 'Union',
    'Intersection', 'Complement', 'Subsets', 'MemberQ',
  ]),
  FunctionGroupSpec('logic', '逻辑', <String>[
    'And', 'Or', 'Not', 'Xor', 'Implies', 'Equivalent', 'Equal', 'Unequal',
    'Less', 'Greater', 'LessEqual', 'GreaterEqual',
  ]),
  FunctionGroupSpec('numeric', '数值与控制', <String>[
    'If', 'Which', 'N', 'Round', 'Floor', 'Ceiling', 'Rationalize', 'RealDigits',
    'Precision', 'Accuracy', 'Chop',
  ]),
  FunctionGroupSpec('complex', '复数', <String>[
    'Re', 'Im', 'Conjugate', 'Arg', 'ComplexExpand',
  ]),
  FunctionGroupSpec('random', '随机', <String>[
    'Random', 'RandomInteger', 'RandomReal', 'RandomComplex', 'SeedRandom',
    'RandomChoice', 'RandomSample',
  ]),
  FunctionGroupSpec('transform', '变换与优化', <String>[
    'LaplaceTransform', 'InverseLaplaceTransform', 'ZTransform', 'InverseZTransform',
    'Minimize', 'Maximize', 'FindMinimum', 'FindMaximum', 'NMinimize', 'NMaximize',
    'Fit', 'LinearModelFit', 'FindFit',
  ]),
  FunctionGroupSpec('misc', '杂项', <String>[
    'Total', 'Accumulate',
  ]),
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
