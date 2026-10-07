package com.autoledger.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import com.autoledger.portability.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun ImportPanel(model: DataBackupViewModel, busy: Boolean) {
    val doc by model.importDocument.collectAsStateWithLifecycle()
    val preview by model.importPreview.collectAsStateWithLifecycle()
    val mapping by model.columnMapping.collectAsStateWithLifecycle()
    val categories by model.categoryMapping.collectAsStateWithLifecycle()
    val duplicates by model.duplicateCount.collectAsStateWithLifecycle()
    val adapter by model.adapter.collectAsStateWithLifecycle()
    val source by model.selectedSource.collectAsStateWithLifecycle()
    val worksheets by model.worksheets.collectAsStateWithLifecycle()
    val resultProblems by model.importResultProblems.collectAsStateWithLifecycle()
    var mappingOpen by rememberSaveable { mutableStateOf(false) }
    var direction by rememberSaveable { mutableStateOf<TransactionType?>(null) }
    var skip by rememberSaveable { mutableStateOf(true) }
    var problemPage by rememberSaveable { mutableIntStateOf(0) }
    var categoryPage by rememberSaveable { mutableIntStateOf(0) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> model.readCsv(uri) } }
    Text("识别来源", style = MaterialTheme.typography.titleSmall)
    val sources=listOf("auto" to "自动识别", "wechat" to "微信", "alipay" to "支付宝", "csv" to "Excel / CSV") + ImportAdapters.thirdParty.map { it.id to "${it.label}（通用映射）" }
    Choice("来源", sources.first { it.first==source }.second, !busy, sources) { model.selectSource(it) }
    Text(adapter.supportNote, style = MaterialTheme.typography.bodySmall)
    Button(onClick = { problemPage=0;categoryPage=0;mappingOpen=false;open.launch(arrayOf("*/*")) }, enabled = !busy) { Text("选择账单文件") }
    Text("支持 .xlsx 和 .csv，直接在手机解析。暂不支持旧式 .xls、加密工作簿和账单压缩包。金额按人民币处理。",style=MaterialTheme.typography.bodySmall)
    doc?.let { file ->
        Text("${file.fileName} · ${file.rows.size} 行 · ${file.encoding}")
        Text("识别为 ${adapter.label}${file.sheetName?.let { " · 工作表 $it" }.orEmpty()}")
        if(worksheets.size>1) Choice("工作表",file.sheetName.orEmpty(),!busy,worksheets.map { it to it.sheetName.orEmpty() }) { model.selectSheet(it) }
        TextButton(onClick={mappingOpen=!mappingOpen}) { Text(if(mappingOpen)"收起字段映射" else "查看 / 调整字段映射") }
        if(mappingOpen || preview==null) {
        if(file.sheetName==null) Row { TextButton(onClick={model.changeEncoding("UTF-8")},enabled=!busy){Text("UTF-8")}; TextButton(onClick={model.changeEncoding("GB18030")},enabled=!busy){Text("GBK / GB18030")} }
        Text("字段映射",style=MaterialTheme.typography.titleSmall)
        ImportField.entries.forEach { field ->
            Choice(field.label, mapping[field]?.let { "第 ${it+1} 列：${file.headers[it]}" } ?: "不使用",!busy,
                listOf(null to "不使用") + file.headers.mapIndexed { i,h -> i to "第 ${i+1} 列：$h" }) { model.mapColumn(field,it) }
        }
        Choice("无法识别的方向", direction?.label() ?: "标记问题，暂不导入",!busy,
            listOf(null to "标记问题，暂不导入") + TransactionType.entries.map { it to it.label() }) { direction=it; model.importPreview.value=null }
        Text("方向列为空时按金额正负推断；正数收入、负数支出。若源文件全为正数，请映射方向列或指定方向。",style=MaterialTheme.typography.bodySmall)
        Text(file.rows.take(2).joinToString("\n") { it.joinToString(" | ").take(240) },style=MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick={problemPage=0;categoryPage=0;model.previewImport(direction)},enabled=!busy){Text("确认映射并预览")}
        }
    }
    preview?.let { result ->
        Text("识别来源：${adapter.label}", style = MaterialTheme.typography.titleSmall)
        Text("识别 ${result.records.size} 笔", style = MaterialTheme.typography.titleMedium)
        Text(TransactionType.entries.joinToString(" · ") { type -> "${type.label()} ${result.records.count { it.direction == type }}" })
        Text("无法识别 ${result.problems.size} · 可能重复 $duplicates 笔")
        result.warnings.forEach { Text(it,color=if(it.contains("推断"))MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall) }
        if(categories.isNotEmpty()) {
            Text("外部分类映射（确认导入后按已确认分类保存）")
            val names=categories.keys.toList()
            names.drop(categoryPage*10).take(10).forEach { name -> Choice(name,categories[name]?.label ?: "未分类",!busy,
                listOf(null to "未分类")+Category.entries.map { it to it.label }) { model.mapCategory(name,it) } }
            Pager(categoryPage,names.size,10) { categoryPage=it }
        }
        val displayZone=if(adapter.id in listOf("wechat","alipay"))ZoneId.of("Asia/Shanghai") else ZoneId.systemDefault()
        val format = remember(displayZone) { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(displayZone) }
        Text("前 20 笔预览")
        Text("预览时区：$displayZone",style=MaterialTheme.typography.bodySmall)
        result.records.take(20).forEach { row ->
            Text("${format.format(Instant.ofEpochMilli(row.dateTime))} · ${row.direction.label()} ¥${row.amount.toPlainString()}\n${row.merchant ?: "无商户"} · ${row.categoryName?.let { categories[it]?.label ?: "未分类" } ?: "导入后给出分类建议"}",style=MaterialTheme.typography.bodySmall)
        }
        if(result.problems.isNotEmpty()) {
            Text("问题记录（不会写入）：")
            result.problems.drop(problemPage*20).take(20).forEach { Text("第 ${it.row} 条 CSV 记录：${it.reason}",style=MaterialTheme.typography.bodySmall) }
            Pager(problemPage,result.problems.size,20) { problemPage=it }
        }
        Row { Checkbox(skip,{skip=it},enabled=!busy); Text(if(skip) "跳过重复项（默认）" else "全部导入，保留可能重复的账单") }
        Button(onClick={model.confirmImport(skip)},enabled=!busy&&result.records.isNotEmpty()) { Text("确认导入 ${result.records.size} 笔候选账单") }
    }
    if(resultProblems.isNotEmpty() && doc==null) {
        Text("本次未导入记录的原因：")
        resultProblems.drop(problemPage*20).take(20).forEach { Text("第 ${it.row} 条：${it.reason}",style=MaterialTheme.typography.bodySmall) }
        Pager(problemPage,resultProblems.size,20){problemPage=it}
    }
}

@Composable internal fun <T> Choice(label:String, selected:String, enabled:Boolean, options:List<Pair<T,String>>, onSelect:(T)->Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box { OutlinedButton(onClick={expanded=true},enabled=enabled,modifier=Modifier.fillMaxWidth()) { Text("$label：$selected") }
        DropdownMenu(expanded,{expanded=false},modifier=Modifier.heightIn(max=320.dp)) { options.forEach { (value,text) -> DropdownMenuItem(text={Text(text)},onClick={expanded=false;onSelect(value)}) } }
    }
}
@Composable private fun Pager(page:Int,count:Int,size:Int,onPage:(Int)->Unit) {
    if(count>size) Row { TextButton(onClick={onPage(page-1)},enabled=page>0){Text("上一页")}; Text("${page+1} / ${(count+size-1)/size}"); TextButton(onClick={onPage(page+1)},enabled=(page+1)*size<count){Text("下一页")} }
}
internal fun TransactionType.label():String = when(this) { TransactionType.EXPENSE->"支出";TransactionType.INCOME->"收入";TransactionType.REFUND->"退款";TransactionType.TRANSFER->"转账 / 不计收支" }
