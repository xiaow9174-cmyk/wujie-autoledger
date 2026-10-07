package com.autoledger.portability

import com.autoledger.data.model.TransactionType
import java.time.ZoneId

/** Vendor adapters use verified column signatures and never write to Room. */
abstract class BillImportAdapter(override val id:String,override val label:String,override val supportNote:String):ImportAdapter {
    override fun parse(document:CsvImportDocument,options:ImportOptions):ImportPreview {
        require(canHandle(document)) { "文件表头不符合$label，请选择自动识别或 Excel / CSV 映射" }
        val typeIndex=document.headers.indexOfFirst { CsvColumnDetector.normalize(it)=="交易类型" }
        val body=document.rows.dropLastWhile { row -> val cells=row.filter(String::isNotBlank); cells.isEmpty() || (cells.size==1 && Regex("[-=]{3,}.*|共\\s*[0-9,]+\\s*[笔条].*").matches(cells.single().trim())) }
        val result=CsvImportEngine.parse(document.copy(rows=body),options,id,rowDirection={row,map ->
            val direction=map[ImportField.DIRECTION]?.let { row.getOrNull(it) }.orEmpty().trim()
            val type=row.getOrNull(typeIndex).orEmpty().trim()
            val status=map[ImportField.STATUS]?.let { row.getOrNull(it) }.orEmpty().trim()
            when {
                type.endsWith("-退款") || type=="退款" || direction=="退款" -> TransactionType.REFUND
                direction=="收入" && status.contains("退款") -> TransactionType.REFUND
                direction in listOf("/","-","中性交易","不计收支","不计入收支") -> TransactionType.TRANSFER
                else -> CsvImportEngine.direction(direction)
            }
        },rowProblem={row,map ->
            val status=map[ImportField.STATUS]?.let { row.getOrNull(it) }.orEmpty().trim()
            when {
                status.contains("关闭") || status.contains("失败") || status.contains("待支付") || status.contains("等待付款") || status.contains("已取消") -> "未完成交易（$status），不入账"
                status.isNotEmpty() && !successfulStatus(status) -> "交易状态“$status”需要确认，暂不入账"
                else -> null
            }
        },zone=ZoneId.of("Asia/Shanghai"))
        return result.copy(warnings=result.warnings + "原支出保留支出方向；独立退款流水记为退款。中性交易记为转账，不计入收支。时间按中国标准时间解析。")
    }
    private fun successfulStatus(s:String):Boolean = s in setOf("支付成功","交易成功","转账成功","退款成功","退款完成","已全额退款","已退款","已收钱","已转账","已存入零钱","已转入零钱通","资金已到账","交易完成","已到账","已收款") || Regex("已退款[（(]?¥?[0-9]+(?:\\.[0-9]{1,2})?[)）]?").matches(s)
}

class WeChatBillImportAdapter:BillImportAdapter("wechat","微信","直接选择微信导出的 XLSX 或 CSV 账单，自动识别交易与退款。") {
    override fun canHandle(document:CsvImportDocument):Boolean { val h=document.headers.map(CsvColumnDetector::normalize); return "交易时间" in h && "交易单号" in h && "收/支" in h && ("商户单号" in h || "当前状态" in h) }
}
class AlipayBillImportAdapter:BillImportAdapter("alipay","支付宝","直接选择支付宝导出的 CSV 账单，也可读取相同表头的 XLSX。") {
    override fun canHandle(document:CsvImportDocument):Boolean { val h=document.headers.map(CsvColumnDetector::normalize); return "交易时间" in h && "收/支" in h && ("交易订单号" in h || ("交易分类" in h && "商家订单号" in h)) }
}
open class PlainLedgerImportAdapter(id:String,label:String):GenericCsvImportAdapter(id,label) {
    override val supportNote="未取得${label}的真实导出样本；通过通用 Excel / CSV 字段映射导入，请核对后确认。"
    override fun canHandle(document:CsvImportDocument)=false
}
object QianjiImportAdapter:PlainLedgerImportAdapter("qianji","钱迹")
object YimuImportAdapter:PlainLedgerImportAdapter("yimu","一木记账")
object SuishoujiImportAdapter:PlainLedgerImportAdapter("suishouji","随手记")
object SharkAccountingImportAdapter:PlainLedgerImportAdapter("shark","鲨鱼记账")

object ImportAdapters {
    val csv=GenericCsvImportAdapter(label="Excel / CSV")
    val known=listOf(WeChatBillImportAdapter(),AlipayBillImportAdapter())
    val thirdParty=listOf(QianjiImportAdapter,YimuImportAdapter,SuishoujiImportAdapter,SharkAccountingImportAdapter)
    val all:List<ImportAdapter> = listOf(csv)+known+thirdParty
    fun detect(document:CsvImportDocument):ImportAdapter=known.firstOrNull { it.canHandle(document) } ?: csv
    fun byId(id:String):ImportAdapter=all.firstOrNull { it.id==id } ?: csv
}
