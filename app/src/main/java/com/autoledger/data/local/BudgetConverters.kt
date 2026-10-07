package com.autoledger.data.local

import androidx.room.TypeConverter

/**
 * 预算预警相关枚举的存储转换，与 [CategoryConverters] 同一原则：
 * 存枚举名（稳定标识），遇到不认识的存量值返回 null 而不是让 App 起不来。
 */
class BudgetConverters {

    @TypeConverter
    fun fromThresholdType(value: BudgetThresholdType?): String? = value?.name

    @TypeConverter
    fun toThresholdType(value: String?): BudgetThresholdType? =
        value?.let { name -> BudgetThresholdType.entries.firstOrNull { it.name == name } }

    @TypeConverter
    fun fromRepeatPolicy(value: BudgetRepeatPolicy?): String? = value?.name

    @TypeConverter
    fun toRepeatPolicy(value: String?): BudgetRepeatPolicy? =
        value?.let { name -> BudgetRepeatPolicy.entries.firstOrNull { it.name == name } }
}
