package com.autoledger.data.local

import androidx.room.TypeConverter
import com.autoledger.data.model.Category
import com.autoledger.data.model.TimeBucket
import com.autoledger.data.model.TransactionType

/**
 * 分类相关枚举的存储转换。
 *
 * 存枚举名而不是中文 label：label 是显示文案，会变；枚举名是标识。
 * 遇到不认识的存量值返回 null，而不是抛异常——数据库里出现未知值不应该让 App 起不来。
 */
class CategoryConverters {

    @TypeConverter
    fun fromCategory(value: Category?): String? = value?.name

    @TypeConverter
    fun toCategory(value: String?): Category? =
        value?.let { name -> Category.entries.firstOrNull { it.name == name } }

    @TypeConverter
    fun fromTransactionType(value: TransactionType?): String? = value?.name

    @TypeConverter
    fun toTransactionType(value: String?): TransactionType? =
        value?.let { name -> TransactionType.entries.firstOrNull { it.name == name } }

    @TypeConverter
    fun fromTimeBucket(value: TimeBucket?): String? = value?.name

    @TypeConverter
    fun toTimeBucket(value: String?): TimeBucket? =
        value?.let { name -> TimeBucket.entries.firstOrNull { it.name == name } }
}
