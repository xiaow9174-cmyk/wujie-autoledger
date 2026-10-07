package com.autoledger.data.model

/**
 * 自动归类规则的**匹配字段**——规则拿交易的哪一部分去比。
 *
 * `name` 是稳定标识（落库的就是它），[label] 只用于显示。
 * 三选一是刻意的第一版范围：这三个字段覆盖了「系统判不出分类」时用户手上真正有的信息。
 * 金额条件等新字段 = 加枚举值 + 匹配器加一个分支，不需要动表结构。
 */
enum class MatchField(val label: String) {
    /** 通知来源包名 / 自动记账识别出的 source，例如 `com.icbc`。 */
    SOURCE("来源"),

    /** 商户名，例如 `瑞幸咖啡`。 */
    MERCHANT("商户"),

    /** 原始通知文本 / 解析后的描述文本。 */
    TEXT("交易文本"),
}

/** 匹配方式。[specificity] 决定同优先级下谁先试——越精确越先。 */
enum class MatchType(val label: String, val specificity: Int) {
    /** 完全相等。最精确，优先试。 */
    EXACT("完全匹配", 3),

    /** 前缀。 */
    STARTS_WITH("开头是", 2),

    /** 包含。最宽，最后试。 */
    CONTAINS("包含", 1),
}

/**
 * 规则适用的交易方向。
 *
 * 只有这三档，且**判不出方向的交易只能命中 [ANY]**：`EXPENSE` 规则不接退款、不接转账，
 * 否则「只对支出生效」这句承诺就是假的。
 */
enum class RuleDirection(val label: String) {
    /** 不限方向。 */
    ANY("不限"),

    /** 只对支出生效。 */
    EXPENSE("支出"),

    /** 只对收入生效。 */
    INCOME("收入"),
}
