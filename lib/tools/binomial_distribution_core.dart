/// 二项分布 core 的入口文件。
///
/// 二项与超几何共用 log 空间的组合数实现（见 discrete_distribution_core.dart），
/// 这里只做转发，保持「一工具一 core」的文件约定。
library;

export 'discrete_distribution_core.dart'
    show DiscreteDistributionResult, computeBinomial;
