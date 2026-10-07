package com.autoledger.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.math.BigDecimal

/**
 * 按月覆盖的总预算。金额用 [BigDecimal] 字符串落库。
 *
 * 没有覆盖行的月份回落到 DataStore 里的默认预算（AppSettingsRepository.monthlyBudgetDefault）。
 * 这样「默认 ¥2000」不用每年每月预插数据，改默认值也不动历史月份。
 */
@Entity(
    tableName = "budgets",
    indices = [Index(value = ["yearMonth"], unique = true)],
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** 「2026-09」形态的月份标识。 */
    val yearMonth: String,
    @ColumnInfo(name = "amount") val amount: BigDecimal,
    val createdAt: Long,
)
