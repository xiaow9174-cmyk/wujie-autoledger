package com.autoledger.ui.backup

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.common.SectionCard

@Composable
fun DataBackupScreen(onBack: () -> Unit, onImport: () -> Unit, model: DataBackupViewModel = viewModel()) {
    var start by rememberSaveable { mutableStateOf(LocalDate.now().withDayOfMonth(1).toString()) }
    var end by rememberSaveable { mutableStateOf(LocalDate.now().withDayOfMonth(LocalDate.now().lengthOfMonth()).toString()) }
    var imagePage by rememberSaveable { mutableIntStateOf(0) }
    val message by model.message.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val images by model.images.collectAsStateWithLifecycle()
    val restorePreview by model.restorePreview.collectAsStateWithLifecycle()
    var includeSettings by remember { mutableStateOf(true) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val png = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri -> uri?.let { model.saveImage(it) } }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let { model.exportCsv(it, start, end) } }
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(model::exportBackup) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::readBackup) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenHeader("数据与备份", onBack = onBack)
        SectionCard {
            Text("分享与导出时间范围")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("本月", "上月", "本年").forEachIndexed { i, label -> TextButton(onClick = {
                    val now = LocalDate.now(); val month = now.minusMonths(1)
                    start = when(i) { 1 -> month.withDayOfMonth(1); 2 -> now.withDayOfYear(1); else -> now.withDayOfMonth(1) }.toString()
                    end = when(i) { 1->month.withDayOfMonth(month.lengthOfMonth()); 2->now.withMonth(12).withDayOfMonth(31); else->now.withDayOfMonth(now.lengthOfMonth()) }.toString()
                }) { Text(label) } }
            }
            OutlinedTextField(start, { start = it }, label = { Text("开始日期 yyyy-MM-dd") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(end, { end = it }, label = { Text("结束日期 yyyy-MM-dd") }, modifier = Modifier.fillMaxWidth())
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotBlank()) Text(message)
        SectionCard { Text("分享账单", style = MaterialTheme.typography.titleMedium); Text("生成账单长图，用于保存或分享；记录较多时自动分图")
            Button(onClick = { model.generateImages(start, end) }, enabled = !busy) { Text("生成账单长图") }
            if(images.isNotEmpty()) {
                val page=imagePage.coerceIn(images.indices)
                Choice("预览图片","第 ${page+1} 张",!busy,images.indices.map { it to "第 ${it+1} 张" }){imagePage=it}
                var thumbnail by remember(images[page]) { mutableStateOf<android.graphics.Bitmap?>(null) }
                LaunchedEffect(images[page]) {
                    val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        android.graphics.BitmapFactory.decodeFile(
                            images[page].absolutePath,
                            android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 },
                        )
                    }
                    thumbnail = decoded
                }
                thumbnail?.let { Image(it.asImageBitmap(),contentDescription="账单长图预览",modifier=Modifier.fillMaxWidth().heightIn(max=420.dp)) }
                Text("${images.size} 张图片，分享包含商户和金额")
                TextButton(onClick = { runCatching { com.autoledger.portability.ImageSharing.share(context, images) }.onFailure { android.widget.Toast.makeText(context,"无法打开分享：${it.message}",android.widget.Toast.LENGTH_LONG).show() } },enabled=!busy) { Text("分享全部图片") }
                if(android.os.Build.VERSION.SDK_INT >= 29) TextButton(onClick = {model.saveImages()}, enabled = !busy) { Text("全部保存到相册") }
                TextButton(onClick={model.selectedImage=page;png.launch("误解记账_${page+1}.png")},enabled=!busy){Text("保存当前图片到文件")}
            }
        }
        SectionCard { Text("导出数据", style = MaterialTheme.typography.titleMedium); Text("通用 CSV 与完整本地备份")
            Button(onClick = { csv.launch("误解记账_${start}_${end}.csv") }, enabled = !busy) { Text("导出 CSV") }
            OutlinedButton(onClick = { backup.launch("误解记账备份_${LocalDate.now()}.wjbackup") }, enabled = !busy) { Text("导出完整备份") }
        }
        SectionCard { Text("备份与恢复", style = MaterialTheme.typography.titleMedium); Text("本地明文备份，请保存在信任的位置；完整备份包含所有日期")
            OutlinedButton(onClick = { backup.launch("误解记账备份_${LocalDate.now()}.wjbackup") }, enabled = !busy) { Text("创建备份") }
            OutlinedButton(onClick = { restore.launch(arrayOf("*/*")) }, enabled = !busy) { Text("从备份恢复") }
            restorePreview?.let { doc ->
                Text("${doc.manifest.createdAt} · App ${doc.manifest.appVersion}")
                Text("账单 ${doc.snapshot.transactions.size} · 分类 ${doc.manifest.counts["categories"]} · 预算 ${doc.snapshot.budgets.size} · 规则 ${doc.manifest.counts["rules"]} · 待确认 ${doc.snapshot.pending.size}")
                Text("合并恢复：不删除本地账单。同指纹账单、同月份预算、同键商户/金额规则保留本机值。通知原文不恢复。")
                Row { Checkbox(includeSettings, { includeSettings = it }); Text("恢复备份中的应用设置（将替换当前开关和默认预算，系统授权不变）") }
                Button(onClick = { model.restore(includeSettings) }, enabled = !busy) { Text("确认合并恢复") }
            }
        }
        SectionCard { Text("从其他应用导入", style = MaterialTheme.typography.titleMedium); Text("微信、支付宝、Excel / CSV；文件在手机本地解析")
            Button(onClick=onImport,enabled=!busy){ Text("导入账单") }
        }
    }
}
