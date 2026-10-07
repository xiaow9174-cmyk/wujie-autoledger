package com.autoledger.portability

enum class ImportField(val label: String) {
    TIME("时间（必填）"), AMOUNT("金额（必填）"), DIRECTION("收支方向"), MERCHANT("商户 / 对方"), CATEGORY("分类"), NOTE("备注"), SOURCE("来源"), EXTERNAL_ID("交易单号"), STATUS("交易状态"), DESCRIPTION("商品 / 说明")
}

object CsvColumnDetector {
    /**
     * 字段别名。同一别名**只属于一个字段**——微信把「商品」当商品说明、把「交易对方」当收款方，
     * 若「商品」同时进商户和商品说明，商户列就会被商品名占掉。
     * 方向列里「收/支」必须排在「类型 / 交易类型」之前：微信两列都有，
     * 「交易类型」是「商户消费 / 转账」这类业务标签，不是收支方向。
     */
    private val aliases = mapOf(
        ImportField.TIME to listOf("交易时间", "付款时间", "时间", "日期", "time", "date", "datetime", "创建时间"),
        ImportField.AMOUNT to listOf("金额", "交易金额", "收支金额", "amount", "money"),
        ImportField.DIRECTION to listOf("收/支", "收支", "交易方向", "方向", "income/expense", "direction", "类型", "交易类型"),
        ImportField.MERCHANT to listOf("商户/对方", "交易对方", "商户", "对方", "商家", "merchant", "payee"),
        ImportField.CATEGORY to listOf("分类", "类别", "交易分类", "category"),
        ImportField.NOTE to listOf("备注", "说明", "note", "remark"),
        ImportField.SOURCE to listOf("来源", "source"),
        ImportField.EXTERNAL_ID to listOf("交易单号", "交易订单号", "交易号", "externalid", "订单号", "商家订单号", "商户单号"),
        ImportField.STATUS to listOf("当前状态", "交易状态", "状态", "status"),
        // 微信的「商品」与支付宝的「商品说明」都是商品描述：进同一列，参与自动分类的关键字匹配。
        ImportField.DESCRIPTION to listOf("商品", "商品说明", "description", "product"),
    )
    /**
     * 表头比对前的归一：去掉空白与 BOM，去掉「(元)」这类货币单位括注，去掉「金额/元」「金额元」这类尾缀单位。
     * 单位不参与比对——微信表头写「金额/元」，支付宝写「金额」，同一字段不该要用户手动映射两次。
     */
    fun normalize(value: String) = value.trim().lowercase()
        .replace(Regex("[\\s\\uFEFF]"), "")
        .replace(Regex("[（(][元rmbcny]+[）)]"), "")
        .replace(Regex("[/_]?(元|rmb|cny)$"), "")
    fun detect(headers: List<String>): Map<ImportField, Int> {
        val normalized = headers.map(::normalize)
        return aliases.mapNotNull { (field, names) -> names.firstNotNullOfOrNull { alias -> normalized.indexOf(normalize(alias)).takeIf { it >= 0 } }?.let { field to it } }.toMap()
    }
    fun findHeader(rows: List<List<String>>): Int = rows.take(100).indexOfFirst {
        val fields = detect(it); ImportField.TIME in fields && ImportField.AMOUNT in fields
    }.takeIf { it >= 0 } ?: 0
}
