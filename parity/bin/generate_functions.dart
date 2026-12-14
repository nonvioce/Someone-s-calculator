// 从 Dart 源码（lib/symja_functions.dart）生成函数面板目录 JSON。
//
// 运行：cd parity && dart run bin/generate_functions.dart
// 输出：
//   · parity/build/functions.json（CI 产物，可与 golden 对照）
//   · native/app/src/main/assets/functions.json（Android 运行时读取的同一份清单）
//
// 名字、中文说明全部来自 Dart 源码，分组在 parity/lib/function_catalog.dart 里校验
// （无重复、无漏项）。generate_golden.dart 也会把同一份 catalog 写进 golden.json。
import 'dart:convert';
import 'dart:io';

import '../lib/function_catalog.dart';

void main() {
  final catalog = buildFunctionCatalog();
  final encoded = const JsonEncoder.withIndent('  ').convert(catalog);

  Directory('build').createSync(recursive: true);
  File('build/functions.json').writeAsStringSync(encoded);

  final assetsDir = Directory('../native/app/src/main/assets');
  assetsDir.createSync(recursive: true);
  File('${assetsDir.path}/functions.json').writeAsStringSync(encoded);

  stdout.writeln(
    'wrote build/functions.json + assets/functions.json '
    '(${catalog['counts']})',
  );
}
