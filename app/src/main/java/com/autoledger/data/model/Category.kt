package com.autoledger.data.model

/**
 * 内置支出分类。
 *
 * `name`（枚举名）是稳定标识，会写进数据库；[label] 只用于显示，可以随时改。
 * 不要把 label 落库——改文案会让老数据对不上。
 */
enum class Category(val label: String) {
    FOOD("餐饮"),
    TRANSPORT("交通"),
    SHOPPING("购物"),
    ENTERTAINMENT("娱乐"),
    UTILITIES("生活缴费"),
    MEDICAL("医疗"),
    EDUCATION("教育"),
    HOUSING("住房"),
    TRAVEL("旅行"),
    DIGITAL("数码"),
    TRANSFER("转账"),
    OTHER("其他"),
}
