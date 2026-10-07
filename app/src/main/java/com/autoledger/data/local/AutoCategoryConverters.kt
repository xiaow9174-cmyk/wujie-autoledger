package com.autoledger.data.local

import androidx.room.TypeConverter
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.MatchType
import com.autoledger.data.model.RuleDirection

/**
 * 自动归类规则枚举的存储转换。
 *
 * 存枚举名而不是中文 label：label 是显示文案，会变；枚举名才是标识。
 * 遇到不认识的存量值返回 null 而不是抛异常——数据库里出现未知值不该让 App 起不来
 * （沿用 [CategoryConverters] 的处理方式）。
 */
class AutoCategoryConverters {

    @TypeConverter
    fun fromMatchField(value: MatchField?): String? = value?.name

    @TypeConverter
    fun toMatchField(value: String?): MatchField? =
        value?.let { name -> MatchField.entries.firstOrNull { it.name == name } }

    @TypeConverter
    fun fromMatchType(value: MatchType?): String? = value?.name

    @TypeConverter
    fun toMatchType(value: String?): MatchType? =
        value?.let { name -> MatchType.entries.firstOrNull { it.name == name } }

    @TypeConverter
    fun fromRuleDirection(value: RuleDirection?): String? = value?.name

    @TypeConverter
    fun toRuleDirection(value: String?): RuleDirection? =
        value?.let { name -> RuleDirection.entries.firstOrNull { it.name == name } }
}
