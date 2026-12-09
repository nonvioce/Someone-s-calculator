import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';

/// 会话存档：Symja 定义 + 命令历史。
///
/// 写入走「临时文件 + 改名」，保证原子性：写到一半被杀不会留下半个坏存档，
/// 否则下次启动 JSON 解析失败就会丢掉全部变量。
class SessionStore {
  static const _version = 1;

  /// 存档文件名。设置另存一个文件 —— 会话存档会被工具/控制台频繁重写，
  /// 混在一个文件里就意味着「存历史」和「存设置」要互相读改写。
  SessionStore({this.fileName = 'session.json'});

  final String fileName;

  Future<File> _file() async {
    final dir = await getApplicationDocumentsDirectory();
    return File('${dir.path}/$fileName');
  }

  /// 串行化保存用：上一次保存的 future（已归一化成不抛）。
  ///
  /// 同一个实例上的多次 `save()` 必须排队：工具页/控制台会连着触发好几次，
  /// 并发写同一个临时文件会互相覆盖，改名那一步还会因为文件已被别人改走而失败。
  Future<void> _tail = Future<void>.value();

  /// 临时文件名序号。配合时间戳保证同一次进程内也不会撞名。
  int _tmpSeq = 0;

  /// 读存档。任何异常都当成「没有存档」返回 null —— 存档问题绝不能挡住启动。
  Future<Map<String, dynamic>?> load() async {
    try {
      final f = await _file();
      if (!f.existsSync()) return null;
      final decoded = jsonDecode(await f.readAsString());
      if (decoded is! Map<String, dynamic>) return null;
      if (decoded['version'] != _version) return null;
      return decoded;
    } catch (e) {
      debugPrint('读取存档失败，按空存档处理: $e');
      return null;
    }
  }

  /// 写存档。并发调用会**排队**：后一次等前一次真正写完再开始。
  Future<void> save(Map<String, dynamic> data) {
    final next = _tail.then((_) => _write(data));
    // 队列本身不能因为某一次失败而断掉，否则后面的保存永远不再执行。
    _tail = next.then((_) {}, onError: (Object _) {});
    return next;
  }

  Future<void> _write(Map<String, dynamic> data) async {
    try {
      final f = await _file();
      // 临时文件名带唯一后缀：固定 `.tmp` 时两次并发保存会写同一个文件，
      // 内容互相覆盖，改名还可能失败。
      final tmp = File(
        '${f.path}.${DateTime.now().microsecondsSinceEpoch}.${_tmpSeq++}.tmp',
      );
      await tmp.writeAsString(
        jsonEncode(<String, dynamic>{'version': _version, ...data}),
        flush: true,
      );
      await tmp.rename(f.path);
    } catch (e) {
      debugPrint('写入存档失败: $e');
    }
  }
}
