/// 超几何分布 core 的入口文件。
///
/// 与二项分布共用 log 空间的组合数实现（见 discrete_distribution_core.dart）。
library;

export 'discrete_distribution_core.dart'
    show DiscreteDistributionResult, computeHypergeometric;
