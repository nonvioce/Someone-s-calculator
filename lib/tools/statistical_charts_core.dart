import 'core_util.dart';

/// 统计图表（条形 / 折线 / 饼图 / 雷达）的纯数据层。
///
/// 这里没有数学计算，只把「标签 + 数值」变成坐标与百分比；解析和校验放在
/// core 里，Widget 只负责画。
class StatisticalChartsResult {
  const StatisticalChartsResult({
    required this.type,
    required this.labels,
    required this.values,
    required this.minY,
    required this.maxY,
    required this.percentages,
    required this.radarSupported,
  });

  final String type;
  final List<String> labels;
  final List<double> values;
  final double minY;
  final double maxY;

  /// 饼图百分比；总量为 0 时为空列表（不显示百分比）。
  final List<double>? percentages;

  /// 雷达图至少 3 个点。
  final bool radarSupported;

  Map<String, Object?> toJson() => <String, Object?>{
        'type': type,
        'labels': labels,
        'values': values,
        'minY': minY,
        'maxY': maxY,
        if (percentages != null) 'percentages': percentages,
        'radarSupported': radarSupported,
      };
}

const statisticalChartTypes = <String>['bar', 'line', 'pie', 'radar'];

StatisticalChartsResult computeStatisticalCharts({
  required String type,
  required List<List<String>> rows,
}) {
  if (!statisticalChartTypes.contains(type)) {
    throw ToolInputException('未知图表类型：$type');
  }

  final labels = <String>[];
  final values = <double>[];

  for (var i = 0; i < rows.length; i++) {
    final row = rows[i];
    final label = row.isNotEmpty ? row[0].trim() : '';
    final raw = row.length > 1 ? row[1].trim() : '';
    if (label.isEmpty && raw.isEmpty) continue;
    if (raw.isEmpty) {
      throw ToolInputException('第 ${i + 1} 行的数值不能为空');
    }
    final v = double.tryParse(raw);
    if (v == null || !v.isFinite) {
      throw ToolInputException('第 ${i + 1} 行的「$raw」不是有效数字');
    }
    if (type == 'pie' && v < 0) {
      throw ToolInputException('饼图的数值不能为负数（第 ${i + 1} 行：$raw）');
    }
    values.add(v);
    labels.add(label.isEmpty ? '第${i + 1}项' : label);
  }

  if (values.isEmpty) {
    throw const ToolInputException('请至少填写一行有效数据');
  }

  var maxV = values.first;
  var minV = values.first;
  for (final v in values) {
    if (v > maxV) maxV = v;
    if (v < minV) minV = v;
  }

  List<double>? percentages;
  if (type == 'pie') {
    var total = 0.0;
    for (final v in values) {
      total += v;
    }
    if (!total.isFinite) {
      throw const ToolInputException('饼图数值之和过大');
    }
    percentages = total == 0
        ? const <double>[]
        : <double>[for (final v in values) v / total * 100];
  }

  return StatisticalChartsResult(
    type: type,
    labels: labels,
    values: values,
    minY: minV >= 0 ? 0 : minV * 1.2,
    maxY: maxV <= 0 ? 1 : maxV * 1.2,
    percentages: percentages,
    radarSupported: values.length >= 3,
  );
}
