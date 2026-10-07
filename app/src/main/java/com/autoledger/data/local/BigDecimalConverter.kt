package com.autoledger.data.local

import androidx.room.TypeConverter
import java.math.BigDecimal

/**
 * 金额的存储转换。
 *
 * 以字符串落库，而不是 REAL —— SQLite 的 REAL 是浮点，金额一旦经过浮点运算就会出现
 * 0.1 + 0.2 那一类误差。
 */
class BigDecimalConverter {

    @TypeConverter
    fun fromBigDecimal(value: BigDecimal): String = value.toPlainString()

    @TypeConverter
    fun toBigDecimal(value: String): BigDecimal = BigDecimal(value)
}
