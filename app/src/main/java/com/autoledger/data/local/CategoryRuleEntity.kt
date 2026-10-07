package com.autoledger.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.autoledger.data.model.Category
import com.autoledger.data.model.TimeBucket

/**
 * 用户教出来的分类规则。
 *
 * 原始设计（PROJECT_CONTEXT 第 10 节阶段四）是按「商户关键词」建规则，但微信支付通知里没有
 * 商户名（第 4 节已确认）。能用的稳定特征只剩**金额 + 时段**，所以规则的键换成这两个。
 *
 * 规则只在事务写入时参与一次判断，之后不再回溯已记的账——否则用户新教一条规则，
 * 历史记录会集体改分类，那不是「学习」，是篡改。
 */
@Entity(
    tableName = "category_rules",
    indices = [Index(value = ["amountText", "timeBucket"], unique = true)],
)
data class CategoryRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,

    /** 精确金额，字符串形式，格式与 `transactions.amount` 一致（两位小数）。 */
    val amountText: String,

    val timeBucket: TimeBucket,

    val category: Category,

    val createdAt: Long,
)
