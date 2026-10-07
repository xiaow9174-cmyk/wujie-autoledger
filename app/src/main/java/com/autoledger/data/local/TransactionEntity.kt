package com.autoledger.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import java.math.BigDecimal

/**
 * 交易表。目前只有微信支付一个来源，字段按将来加支付宝时能直接扩展来定。
 *
 * 金额是 [BigDecimal]，通过 [BigDecimalConverter] 以字符串落库，绝不用 Float/Double。
 *
 * `fingerprint` 上的唯一索引用于抑制同一条通知被重复投递时重复入账。注意微信可能对同一笔交易
 * 更新原通知——那种情况下时间和文本会变，指纹不同，仍然会被记成两条，这是正确行为；
 * 只有所有字段都完全相同的重复投递才会被忽略。
 */
@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["fingerprint"], unique = true),
        Index(value = ["occurredAt"]),
        // 「哪些账单用了这个自定义分类」是删除前必查的问题，没有索引就是全表扫。
        Index(value = ["customCategoryId"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,

    val amount: BigDecimal,

    /**
     * 交易类型。v6 新增，默认 [TransactionType.EXPENSE]。
     *
     * 加这一列之前能入账的只有支出，所以迁移时老行标为支出是当时唯一可能的值。
     * 收入 / 退款 / 转账目前只可能来自手动记账，自动解析器不会产出它们——
     * 没有真机样本就不猜格式（见 [com.autoledger.data.model.TransactionType]）。
     */
    val transactionType: TransactionType,

    /**
     * 商户名。通知解析时为 null，用户可手动补录。微信支付通知不含商户名（2026-09-22 真机样本确认，
     * 且扫商户码付款同样如此）。保留字段是为了将来其他来源或场景可能带出商户名。
     */
    val merchant: String?,

    /** 交易发生时间，取自通知的 postTime。 */
    val occurredAt: Long,

    /** 来源包名，例如 com.tencent.mm。 */
    val sourcePackage: String,
    val sourceNotificationKey: String,
    val sourceNotificationId: Int,

    /** 通知原文，保留用于排查解析问题。 */
    val rawNotificationText: String,

    /** 分类。null 表示未分类——既没有规则命中，内置建议也没给出高置信度判断。 */
    val category: Category?,

    /**
     * 该分类是否已由用户确认。
     *
     * false 表示它只是系统给出的**推测**，界面上必须与已确认的区分开：错的分类若被当成事实，
     * 会连带污染统计，而用户不会知道哪几笔是猜的。用户确认或修改后置为 true；仅明确勾选后学习规则。旧版还需结合 categoryOrigin 判断。
     */
    @ColumnInfo(defaultValue = "0")
    val userConfirmed: Boolean,

    @ColumnInfo(defaultValue = "'LEGACY'")
    val categoryOrigin: String = "LEGACY",

    /**
     * 备注。手动记账可填；自动记账为 null——通知原文已经在 [rawNotificationText] 里，
     * 不要把机器内容塞进用户备注字段。
     */
    val note: String? = null,

    /**
     * 退款关联的原交易 id（REFUND 用）。v7 预留列，本轮不提供关联 UI，恒为 null；
     * 先把列建好，避免下一次 schema 变更只为它再发一版。
     */
    val relatedTransactionId: Long? = null,

    val fingerprint: String,
    val createdAt: Long,

    /**
     * 引用的自定义分类 id，v13 新增；内置分类与所有历史账单恒为 null。
     *
     * 与 [category] 并存而不是替换它：`null` 走原来的 [category]，非 null 则以自定义分类为准。
     * 展示时自定义分类优先——选了自定义分类的账单会同时带一个 [Category.OTHER] 兜底值，
     * 但界面读的是这一列，所以绝不会显示成「其他」。
     *
     * **没有外键约束**：删分类时绝不能连带删账单，删除由
     * `CustomCategoryRepository` 在事务里先改绑再删。
     */
    val customCategoryId: Long? = null,

    /**
     * 用户是否亲手改过这笔账的商户字段（改成别的名字，或者主动清空）。v14 新增。
     *
     * 为 true 时**增强识别不得再自动补商户**：用户清空商户就是要它空着，
     * 界面从支付结果页读到一个名字再填回去，等于用弱证据无声地推翻用户的明确动作。
     * 老行默认 false —— 这是**推定值**：v14 之前没有「改商户」这个动作可记，
     * 而 false 的语义正好是「可以自动补全」，正是当时的实际行为。
     */
    @ColumnInfo(defaultValue = "0")
    val merchantEditedByUser: Boolean = false,
) {
    val confirmedByUser: Boolean get() = userConfirmed && categoryOrigin == "USER"

    /** 展示用的自定义分类优先判定：只有带 id 时才说明这笔账属于自定义分类。 */
    val hasCustomCategory: Boolean get() = customCategoryId != null
}
