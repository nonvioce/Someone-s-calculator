import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:provider/provider.dart';

import 'settings.dart';
import 'theme/md3_tokens.dart';

/// MCP 服务器的控制通道。
const MethodChannel mcpChannel = MethodChannel('com.nonvioce.cal/mcp');

/// MCP 服务器的状态。
class McpStatus {
  final bool running;
  final int port;
  final List<String> tools;
  final String? error;

  const McpStatus({
    required this.running,
    required this.port,
    this.tools = const [],
    this.error,
  });

  /// 局域网地址。真正的 IP 由服务端在状态里给出，这里只是兜底显示。
  String get endpoint => 'http://<本机 IP>:$port/mcp';

  static const idle = McpStatus(running: false, port: 0);
}

/// 读写 MCP 服务器状态。
///
/// 按设计（Q18/Q25），MCP 是**只读 + 求值**的服务：AI 客户端能算、能取会话状态、
/// 能读语法文档，但**不能**往里塞代码或文件 —— 插件相关的五个工具已经全部删掉，
/// 也没有 Rhino。
class McpController extends ChangeNotifier {
  McpStatus status = McpStatus.idle;
  bool busy = false;

  Future<void> refresh() async {
    try {
      final m = await mcpChannel.invokeMapMethod<String, dynamic>('status');
      status = _parse(m);
    } on PlatformException catch (e) {
      status = McpStatus(running: false, port: 0, error: e.message);
    }
    notifyListeners();
  }

  /// 启动。[port] 来自设置页，空则用原生侧的默认端口。
  ///
  /// 服务已经在跑而端口又变了的时候，原生侧会先停再起 —— 否则新端口不生效。
  Future<void> start({int? port}) async {
    busy = true;
    notifyListeners();
    try {
      final m = await mcpChannel.invokeMapMethod<String, dynamic>(
        'start',
        <String, dynamic>{'port': ?port},
      );
      status = _parse(m);
    } on PlatformException catch (e) {
      status = McpStatus(running: false, port: 0, error: e.message);
    } finally {
      // 必须放 finally：MissingPluginException（通道没注册）和 _parse 里的
      // 类型错误都不走上面那个 catch，busy 会永远卡在 true，面板按钮全废。
      busy = false;
      notifyListeners();
    }
  }

  Future<void> stop() async {
    busy = true;
    notifyListeners();
    try {
      await mcpChannel.invokeMethod<Object?>('stop');
      status = McpStatus.idle;
    } on PlatformException catch (e) {
      status = McpStatus(running: false, port: 0, error: e.message);
    } finally {
      busy = false;
      notifyListeners();
    }
  }

  static McpStatus _parse(Map<String, dynamic>? m) {
    if (m == null) return McpStatus.idle;
    return McpStatus(
      running: m['running'] == true,
      port: (m['port'] as num?)?.toInt() ?? 0,
      tools: ((m['tools'] as List?) ?? const []).map((e) => '$e').toList(),
      error: m['error'] as String?,
    );
  }
}

/// 弹出 MCP 控制面板。控制台的 `mcp` 命令走这里。
Future<void> showMcpPanel(BuildContext context) async {
  final ctrl = McpController();
  await ctrl.refresh();
  if (!context.mounted) return;

  await showModalBottomSheet<void>(
    context: context,
    showDragHandle: true,
    builder: (_) => ChangeNotifierProvider.value(
      value: ctrl,
      child: const _McpSheet(),
    ),
  );
}

class _McpSheet extends StatelessWidget {
  const _McpSheet();

  @override
  Widget build(BuildContext context) {
    final ctrl = context.watch<McpController>();
    final s = ctrl.status;
    final scheme = Theme.of(context).colorScheme;

    return SafeArea(
      child: Padding(
        padding: const EdgeInsets.fromLTRB(
          Md3Space.space250,
          Md3Space.space0,
          Md3Space.space250,
          Md3Space.space250,
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Icon(
                  s.running ? Icons.cloud_done_outlined : Icons.cloud_off_outlined,
                  color: s.running ? scheme.primary : scheme.outline,
                ),
                const SizedBox(width: Md3Space.space100),
                Text('MCP 服务器',
                    style: Theme.of(context).textTheme.titleMedium),
                const Spacer(),
                if (s.running)
                  Text('端口 ${s.port}',
                      style: const TextStyle(fontFamily: 'monospace')),
              ],
            ),
            const SizedBox(height: Md3Space.space150),
            const Text(
              '把计算引擎开放给 AI 客户端。只读 + 求值：'
              '对方可以计算、读取当前变量和语法文档，但不能创建插件或写入文件。',
              style: Md3TypeScale.bodyMedium,
            ),
            if (s.error != null) ...[
              const SizedBox(height: Md3Space.space125),
              Text(
                s.error!,
                style: Md3TypeScale.bodyMedium.copyWith(color: scheme.error),
              ),
            ],
            if (s.running && s.tools.isNotEmpty) ...[
              const SizedBox(height: Md3Space.space150),
              Text('暴露的工具（${s.tools.length}）',
                  style: Theme.of(context).textTheme.labelLarge),
              const SizedBox(height: Md3Space.space75),
              Wrap(
                spacing: Md3Space.space75,
                runSpacing: Md3Space.space75,
                children: [
                  for (final t in s.tools)
                    Chip(
                      label: Text(t, style: Md3TypeScale.labelMedium),
                      visualDensity: VisualDensity.compact,
                      materialTapTargetSize:
                          MaterialTapTargetSize.shrinkWrap,
                    ),
                ],
              ),
              const SizedBox(height: Md3Space.space150),
              SelectableText(
                s.endpoint,
                style: Md3TypeScale.bodyMedium.copyWith(
                  fontFamily: 'monospace',
                ),
              ),
            ],
            const SizedBox(height: Md3Space.space200),
            Row(
              children: [
                FilledButton.icon(
                  onPressed: ctrl.busy
                      ? null
                      : () => s.running
                          ? ctrl.stop()
                          : ctrl.start(port: context.read<AppSettings>().mcpPort),
                  icon: Icon(s.running ? Icons.stop : Icons.play_arrow),
                  label: Text(s.running ? '停止' : '启动'),
                ),
                const SizedBox(width: Md3Space.space150),
                TextButton(
                  onPressed: ctrl.busy ? null : ctrl.refresh,
                  child: const Text('刷新'),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
