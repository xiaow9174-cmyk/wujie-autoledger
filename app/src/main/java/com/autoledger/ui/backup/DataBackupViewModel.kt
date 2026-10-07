package com.autoledger.ui.backup

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.autoledger.AutoLedgerApp
import com.autoledger.portability.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.time.LocalDate

class DataBackupViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AutoLedgerApp
    private val files = ExchangeFiles(app)
    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    val images = MutableStateFlow<List<java.io.File>>(emptyList())
    val restorePreview = MutableStateFlow<BackupDocument?>(null)
    val importDocument = MutableStateFlow<CsvImportDocument?>(null)
    val importPreview = MutableStateFlow<ImportPreview?>(null)
    val duplicateCount = MutableStateFlow(0)
    val columnMapping = MutableStateFlow<Map<ImportField, Int>>(emptyMap())
    val categoryMapping = MutableStateFlow<Map<String, com.autoledger.data.model.Category?>>(emptyMap())
    val adapter = MutableStateFlow<ImportAdapter>(ImportAdapters.csv)
    val selectedSource = MutableStateFlow("auto")
    val worksheets = MutableStateFlow<List<CsvImportDocument>>(emptyList())
    val importResultProblems = MutableStateFlow<List<ImportProblem>>(emptyList())
    private var csvUri: Uri? = null
    fun selectAdapter(value: ImportAdapter) {
        selectSource(value.id)
    }
    fun selectSource(id:String) { selectedSource.value=id; importPreview.value=null; importDocument.value?.let { selectSheet(it) } }
    fun selectSheet(document:CsvImportDocument) {
        importPreview.value=null; importDocument.value=document
        adapter.value=if(selectedSource.value=="auto")ImportAdapters.detect(document) else ImportAdapters.byId(selectedSource.value)
        columnMapping.value=CsvColumnDetector.detect(document.headers)
    }
    fun readCsv(uri: Uri, encoding: String? = null) = work("正在解析文件、查找工作表和表头") {
        csvUri = uri; importPreview.value = null; importDocument.value = null; worksheets.value=emptyList(); importResultProblems.value=emptyList()
        val name = app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor -> if(cursor.moveToFirst()) cursor.getString(0) else null } ?: "所选账单文件"
        val documents = files.read(uri) { WorkbookImportReader.read(it, name, encoding) }
        worksheets.value=documents
        selectSheet(documents.first())
        val document=documents.first()
        if(ImportField.TIME in columnMapping.value && ImportField.AMOUNT in columnMapping.value) buildPreview(null)
        "已读取 ${document.rows.size} 行，识别为 ${adapter.value.label}；请核对预览，可展开调整字段映射"
    }
    fun changeEncoding(encoding: String) { csvUri?.let { readCsv(it,encoding) } }
    fun mapColumn(field: ImportField, column: Int?) {
        columnMapping.value = columnMapping.value.toMutableMap().apply { if(column == null) remove(field) else put(field,column) }
        importPreview.value = null
    }
    fun mapCategory(name: String, category: com.autoledger.data.model.Category?) { categoryMapping.value = categoryMapping.value + (name to category) }
    fun previewImport(direction: com.autoledger.data.model.TransactionType?) = work("正在解析并检测重复账单") {
        buildPreview(direction)
        "预览就绪，尚未写入账单"
    }
    private suspend fun buildPreview(direction: com.autoledger.data.model.TransactionType?) {
        val doc = requireNotNull(importDocument.value)
        val parsed = adapter.value.parse(doc,ImportOptions(columnMapping.value,direction))
        duplicateCount.value = ImportRepository(app.database).duplicates(parsed.records)
        categoryMapping.value = parsed.records.mapNotNull { it.categoryName }.distinct().associateWith { ImportCategoryMapper.match(it) }
        importPreview.value = parsed
    }
    fun confirmImport(skipDuplicates: Boolean) = work("正在导入") {
        val preview = requireNotNull(importPreview.value)
        val result = ImportRepository(app.database).import(
            rows = preview.records,
            skipDuplicates = skipDuplicates,
            categories = categoryMapping.value,
            useLearnedCategories = app.settingsRepository.settings.first().categoryLearningEnabled,
            progress = { done,total -> _message.value="正在导入 $done / $total" },
        )
        importResultProblems.value=preview.problems
        importPreview.value = null; importDocument.value = null
        "导入完成：成功 ${result.inserted} 笔，跳过重复 ${result.duplicates} 笔，解析失败 / 排除 ${preview.problems.size} 行"
    }
    fun readBackup(uri: Uri) = work("正在检查备份完整性") {
        restorePreview.value = null
        restorePreview.value = files.read(uri, BackupFormat::read)
        "备份校验通过，请核对预览后确认合并"
    }
    fun restore(includeSettings: Boolean) = work("正在事务恢复") {
        val result = BackupRestoreManager(app.database).restore(requireNotNull(restorePreview.value), includeSettings)
        restorePreview.value = null
        "恢复完成：新增 ${result.inserted} 笔，保留已有 ${result.skipped} 笔；同月份预算和同键学习规则保留本机值"
    }
    fun exportBackup(uri: Uri) = work("正在创建完整备份") {
        val snapshot = BackupManager(app.database, app.settingsRepository).snapshot()
        files.write(uri) { BackupFormat.write(snapshot, it, com.autoledger.BuildConfig.VERSION_NAME, app.database.openHelper.readableDatabase.version) }
        "完整备份已保存：${snapshot.transactions.size} 笔账单（不含通知原文和调试日志）"
    }
    fun generateImages(start: String, end: String) = work("正在绘制账单长图") {
        val range = ExchangeRange(LocalDate.parse(start), LocalDate.parse(end))
        val rows = app.transactionRepository.listInRange(range.startMillis(), range.endMillis())
        val month = java.time.YearMonth.from(range.start)
        val budget = if (range.start.dayOfMonth == 1 && range.endInclusive == month.atEndOfMonth())
            app.budgetRepository.effectiveBudget(month) else null
        val customs = app.customCategoryRepository.all()
        images.value = BillImageExporter.render(rows, range, java.io.File(app.cacheDir, "bill_images/${java.util.UUID.randomUUID()}"), budget, customs)
        "已生成 ${images.value.size} 张长图"
    }
    fun saveImages() = work("正在保存图片") { ImageSharing.saveToGallery(app, images.value); "已保存 ${images.value.size} 张图片到相册" }
    var selectedImage: Int = 0
    fun saveImage(uri: Uri) = work("正在保存 PNG") { val page=selectedImage; files.write(uri) { out -> images.value[page].inputStream().use { it.copyTo(out) } }; "已保存第 ${page+1} 张 PNG" }
    fun exportCsv(uri: Uri, start: String, end: String) = work("正在导出 CSV") {
        val range = ExchangeRange(LocalDate.parse(start), LocalDate.parse(end))
        val rows = app.transactionRepository.listInRange(range.startMillis(), range.endMillis())
        val customs = app.customCategoryRepository.all()
        files.write(uri) { CsvTransactionExporter.write(rows, it, customs) }
        "已导出 ${rows.size} 笔账单"
    }
    private fun work(label: String, action: suspend () -> String) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            _message.value = label
            try { _message.value = withContext(Dispatchers.IO) { action() } }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; _message.value = "操作失败：${e.message}" }
            finally { _busy.value = false }
        }
    }
}
