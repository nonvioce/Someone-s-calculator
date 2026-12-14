/// 更新检查的**纯逻辑**（无 Flutter / dart:io 依赖）。
///
/// 唯一实现源：`lib/update_check.dart` 的 [compareVersions] 委托到这里，
/// `parity/bin/generate_golden.dart` 直接导入本文件生成 golden，Kotlin 侧
/// `parity/UpdateCore.kt` 在 JVM 单测里逐条重放。这样版本比较只有一份 Dart
/// 语义，不复制、不改写，也不会把 `package:flutter` 拖进纯 Dart 的 parity 包。

/// 语义版本比较（SemVer 2.0.0 优先级规则），返回 -1 / 0 / 1。
///
/// - 主、次、修订号按数值比较；缺失段按 0 处理（`1.0` == `1.0.0`）；
/// - 主次修订都相同时，**没有预发布标识的正式版更大**
///   （`1.2.0` > `1.2.0-beta.5`）；
/// - 都有预发布标识时按 `.` 切段逐段比较：纯数字段按数值比，
///   数字段 < 非数字段，非数字段按 ASCII 字典序；前缀相同时段数少的更小
///   （`beta.4` < `beta.4.1`）；
/// - build 元数据（`+13`）不参与比较；
/// - 容忍 `v`/`V` 前缀、空白和无法解析的段（按 0 处理），不抛异常。
int compareVersions(String a, String b) {
  final va = _parseVersion(a);
  final vb = _parseVersion(b);

  final n = va.core.length > vb.core.length
      ? va.core.length
      : vb.core.length;
  for (var i = 0; i < n; i++) {
    final x = i < va.core.length ? va.core[i] : 0;
    final y = i < vb.core.length ? vb.core[i] : 0;
    if (x != y) return x.compareTo(y);
  }

  final pa = va.pre;
  final pb = vb.pre;
  // 正式版 > 预发布版；两者都是正式版才算相同。
  if (pa == null && pb == null) return 0;
  if (pa == null) return 1;
  if (pb == null) return -1;

  final m = pa.length < pb.length ? pa.length : pb.length;
  for (var i = 0; i < m; i++) {
    final cmp = _compareIdentifier(pa[i], pb[i]);
    if (cmp != 0) return cmp;
  }
  // 前缀相同：段数少的更小（beta.4 < beta.4.1）。
  return pa.length.compareTo(pb.length);
}

/// 拆出主版本段与预发布段；build 元数据整段丢弃。
_ParsedVersion _parseVersion(String raw) {
  var s = raw.trim();
  if (s.isNotEmpty && (s[0] == 'v' || s[0] == 'V')) {
    s = s.substring(1);
  }
  // 第一个 '+' 之后是 build 元数据，不参与比较。
  final plus = s.indexOf('+');
  if (plus >= 0) s = s.substring(0, plus);
  // 第一个 '-' 之后是预发布标识；标识本身可以再含 '-'。
  List<String>? pre;
  final dash = s.indexOf('-');
  if (dash >= 0) {
    final tail = s.substring(dash + 1).trim();
    if (tail.isNotEmpty) pre = tail.split('.').map((p) => p.trim()).toList();
    s = s.substring(0, dash);
  }
  final core = s.split('.').map((p) => int.tryParse(p.trim()) ?? 0).toList();
  return _ParsedVersion(core, pre);
}

/// 预发布标识的比较：数字段按数值，数字段 < 非数字段，非数字按 ASCII。
int _compareIdentifier(String a, String b) {
  final aNumeric = _digits.hasMatch(a);
  final bNumeric = _digits.hasMatch(b);
  if (aNumeric && bNumeric) return _compareNumeric(a, b);
  if (aNumeric) return -1;
  if (bNumeric) return 1;
  return a.compareTo(b);
}

/// 按数值比较仅含数字的字符串，允许超过 int 范围（按十进制串比）。
int _compareNumeric(String a, String b) {
  final x = _stripLeadingZeros(a);
  final y = _stripLeadingZeros(b);
  if (x.length != y.length) return x.length.compareTo(y.length);
  return x.compareTo(y);
}

String _stripLeadingZeros(String s) {
  var i = 0;
  while (i < s.length - 1 && s.codeUnitAt(i) == 0x30) {
    i++;
  }
  return s.substring(i);
}

final RegExp _digits = RegExp(r'^\d+$');

/// [compareVersions] 的中间结果：主版本段 + 预发布段。
class _ParsedVersion {
  final List<int> core;
  final List<String>? pre;

  const _ParsedVersion(this.core, this.pre);
}
